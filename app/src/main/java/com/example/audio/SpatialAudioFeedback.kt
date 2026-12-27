package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.lang.ref.WeakReference
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** Subtle synthesized spatial audio cues for XR card interactions and transaction confirmations. */
enum class SpatialAudioCue(val label: String) {
  CARD_SELECT("Card Select"),
  PANEL_FOCUS("Panel Focus"),
  LAYER_TOGGLE("Layer Toggle"),
  TX_CONFIRM("Transaction Confirmed"),
  TX_APPROVE("Payout Approved"),
  TX_BLOCK_OR_REJECT("Action Blocked"),
}

data class SpatialAudioEvent(
  val cue: SpatialAudioCue,
  val azimuthPan: Float,
  val timestampMs: Long,
)

data class SpatialHapticEvent(
  val cue: SpatialAudioCue,
  val hapticConstant: Int,
  val timestampMs: Long,
)

/**
 * Per-user local preference store for spatial audio feedback and synchronized haptics.
 * Stored locally (device-specific audio/tactile output preference, never blocks offline use).
 */
object SpatialAudioPreferences {
  private const val PREFS_NAME = "oistars_spatial_audio_prefs"
  private const val KEY_ENABLED_PREFIX = "enabled_"
  private const val KEY_HAPTICS_ENABLED_PREFIX = "haptics_enabled_"

  fun isEnabled(context: Context, userId: String? = null): Boolean {
    val key = KEY_ENABLED_PREFIX + (userId?.takeIf { it.isNotBlank() } ?: "default")
    return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getBoolean(key, true)
  }

  fun setEnabled(context: Context, userId: String? = null, enabled: Boolean) {
    val key = KEY_ENABLED_PREFIX + (userId?.takeIf { it.isNotBlank() } ?: "default")
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(key, enabled)
      .apply()
  }

  fun isHapticsEnabled(context: Context, userId: String? = null): Boolean {
    val key = KEY_HAPTICS_ENABLED_PREFIX + (userId?.takeIf { it.isNotBlank() } ?: "default")
    return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .getBoolean(key, true)
  }

  fun setHapticsEnabled(context: Context, userId: String? = null, enabled: Boolean) {
    val key = KEY_HAPTICS_ENABLED_PREFIX + (userId?.takeIf { it.isNotBlank() } ?: "default")
    context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
      .edit()
      .putBoolean(key, enabled)
      .apply()
  }
}

/**
 * Generates subtle stereo-panned 16-bit PCM earcons completely in memory.
 * Uses equal-power panning (cos/sin) so cues smoothly localize left (-1f), center (0f), or right (+1f)
 * on headphones, XR headsets, and stereo phone speakers with zero bundled media assets.
 */
object SpatialAudioSynthesizer {
  const val SAMPLE_RATE_HZ = 24_000
  private const val MASTER_GAIN = 0.22 // Deliberately subtle executive earcon volume

  fun computeAzimuthFromScreenX(screenX: Float, viewportWidth: Float): Float {
    if (viewportWidth <= 1f || !screenX.isFinite() || !viewportWidth.isFinite()) return 0f
    return ((screenX / viewportWidth) * 2f - 1f).coerceIn(-0.85f, 0.85f)
  }

  fun renderStereoPcm(cue: SpatialAudioCue, azimuthPan: Float): ShortArray {
    val pan = azimuthPan.coerceIn(-1f, 1f)
    // Equal-power stereo panning angle in [0, PI/2]
    val angle = (pan + 1f) * (PI / 4.0)
    val leftGain = cos(angle)
    val rightGain = sin(angle)

    val notes: List<NoteSpec> = when (cue) {
      SpatialAudioCue.CARD_SELECT -> listOf(
        NoteSpec(freqStart = 660.0, freqEnd = 820.0, startSec = 0.0, durationSec = 0.055, gain = 0.65),
      )
      SpatialAudioCue.PANEL_FOCUS -> listOf(
        NoteSpec(freqStart = 440.0, freqEnd = 523.25, startSec = 0.0, durationSec = 0.085, gain = 0.55),
      )
      SpatialAudioCue.LAYER_TOGGLE -> listOf(
        NoteSpec(freqStart = 740.0, freqEnd = 740.0, startSec = 0.0, durationSec = 0.038, gain = 0.48),
      )
      SpatialAudioCue.TX_CONFIRM -> listOf(
        NoteSpec(freqStart = 523.25, freqEnd = 523.25, startSec = 0.0, durationSec = 0.14, gain = 0.78),
        NoteSpec(freqStart = 783.99, freqEnd = 783.99, startSec = 0.075, durationSec = 0.21, gain = 0.85),
      )
      SpatialAudioCue.TX_APPROVE -> listOf(
        NoteSpec(freqStart = 659.25, freqEnd = 659.25, startSec = 0.0, durationSec = 0.12, gain = 0.70),
        NoteSpec(freqStart = 783.99, freqEnd = 783.99, startSec = 0.06, durationSec = 0.14, gain = 0.72),
        NoteSpec(freqStart = 987.77, freqEnd = 987.77, startSec = 0.125, durationSec = 0.22, gain = 0.82),
      )
      SpatialAudioCue.TX_BLOCK_OR_REJECT -> listOf(
        NoteSpec(freqStart = 240.0, freqEnd = 220.0, startSec = 0.0, durationSec = 0.09, gain = 0.70),
        NoteSpec(freqStart = 185.0, freqEnd = 165.0, startSec = 0.09, durationSec = 0.13, gain = 0.68),
      )
    }

    val totalSec = notes.maxOf { it.startSec + it.durationSec } + 0.015
    val frameCount = (totalSec * SAMPLE_RATE_HZ).roundToInt().coerceAtLeast(1)
    val pcm = ShortArray(frameCount * 2)

    for (frame in 0 until frameCount) {
      val t = frame.toDouble() / SAMPLE_RATE_HZ
      var sample = 0.0
      for (note in notes) {
        val local = t - note.startSec
        if (local in 0.0..note.durationSec) {
          val u = local / note.durationSec
          val freq = note.freqStart + (note.freqEnd - note.freqStart) * u
          val attack = (local / 0.006).coerceIn(0.0, 1.0)
          val decay = exp(-4.8 * u)
          val env = attack * decay
          // Gentle fundamental + airy 2nd harmonic
          val wave = sin(2.0 * PI * freq * local) + 0.18 * sin(4.0 * PI * freq * local)
          sample += wave * env * note.gain
        }
      }
      val normalized = (sample * MASTER_GAIN).coerceIn(-0.95, 0.95)
      pcm[frame * 2] = (normalized * leftGain * Short.MAX_VALUE).roundToInt()
        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
      pcm[frame * 2 + 1] = (normalized * rightGain * Short.MAX_VALUE).roundToInt()
        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
    }
    return pcm
  }

  private data class NoteSpec(
    val freqStart: Double,
    val freqEnd: Double,
    val startSec: Double,
    val durationSec: Double,
    val gain: Double,
  )
}

/**
 * Lightweight, non-blocking spatial audio dispatcher safe for both real devices/XR headsets
 * and headless unit tests. Respects the user's mute toggle and debounces rapid taps.
 */
object SpatialAudioFeedback {
  private const val MIN_CUE_INTERVAL_MS = 28L
  private val audioExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "OistarsSpatialAudio").apply { isDaemon = true }
  }

  @Volatile
  private var enabled: Boolean = true

  @Volatile
  private var hapticsEnabled: Boolean = true

  @Volatile
  private var hostViewRef: WeakReference<View>? = null

  @Volatile
  private var lastPlayedMs: Long = 0L

  private val _lastEvent = MutableStateFlow<SpatialAudioEvent?>(null)
  val lastEvent: StateFlow<SpatialAudioEvent?> = _lastEvent.asStateFlow()

  private val _lastHapticEvent = MutableStateFlow<SpatialHapticEvent?>(null)
  val lastHapticEvent: StateFlow<SpatialHapticEvent?> = _lastHapticEvent.asStateFlow()

  fun isEnabled(): Boolean = enabled

  fun setEnabled(value: Boolean) {
    enabled = value
  }

  fun isHapticsEnabled(): Boolean = hapticsEnabled

  fun setHapticsEnabled(value: Boolean) {
    hapticsEnabled = value
  }

  fun attachHostView(view: View?) {
    hostViewRef = view?.let { WeakReference(it) }
  }

  fun syncFromPreferences(context: Context, userId: String? = null) {
    enabled = SpatialAudioPreferences.isEnabled(context, userId)
    hapticsEnabled = SpatialAudioPreferences.isHapticsEnabled(context, userId)
  }

  fun clearHistoryForTest() {
    _lastEvent.value = null
    _lastHapticEvent.value = null
    lastPlayedMs = 0L
  }

  fun hapticConstantForCue(cue: SpatialAudioCue): Int = when (cue) {
    SpatialAudioCue.CARD_SELECT -> HapticFeedbackConstants.CLOCK_TICK
    SpatialAudioCue.PANEL_FOCUS -> HapticFeedbackConstants.CONTEXT_CLICK
    SpatialAudioCue.LAYER_TOGGLE -> HapticFeedbackConstants.VIRTUAL_KEY
    SpatialAudioCue.TX_CONFIRM -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      HapticFeedbackConstants.CONFIRM
    } else {
      HapticFeedbackConstants.LONG_PRESS
    }
    SpatialAudioCue.TX_APPROVE -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      HapticFeedbackConstants.CONFIRM
    } else {
      HapticFeedbackConstants.LONG_PRESS
    }
    SpatialAudioCue.TX_BLOCK_OR_REJECT -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      HapticFeedbackConstants.REJECT
    } else {
      HapticFeedbackConstants.LONG_PRESS
    }
  }

  fun play(
    cue: SpatialAudioCue,
    azimuthPan: Float = 0f,
    forcePlay: Boolean = false,
  ) {
    val shouldPlayAudio = forcePlay || enabled
    val shouldPlayHaptic = forcePlay || hapticsEnabled
    if (!shouldPlayAudio && !shouldPlayHaptic) return

    val now = System.currentTimeMillis()
    if (!forcePlay && (now - lastPlayedMs) < MIN_CUE_INTERVAL_MS) return
    lastPlayedMs = now

    if (shouldPlayHaptic) {
      val hapticConstant = hapticConstantForCue(cue)
      _lastHapticEvent.value = SpatialHapticEvent(
        cue = cue,
        hapticConstant = hapticConstant,
        timestampMs = now,
      )
      dispatchHapticSafely(hapticConstant)
    }

    if (shouldPlayAudio) {
      val clampedPan = azimuthPan.coerceIn(-1f, 1f)
      _lastEvent.value = SpatialAudioEvent(
        cue = cue,
        azimuthPan = clampedPan,
        timestampMs = now,
      )

      audioExecutor.execute {
        playPcmSafely(cue, clampedPan)
      }
    }
  }

  private fun dispatchHapticSafely(hapticConstant: Int) {
    val view = hostViewRef?.get() ?: return
    runCatching {
      view.post {
        runCatching {
          view.performHapticFeedback(hapticConstant)
        }
      }
    }
  }

  private fun playPcmSafely(cue: SpatialAudioCue, azimuthPan: Float) {
    var track: AudioTrack? = null
    try {
      val pcm = SpatialAudioSynthesizer.renderStereoPcm(cue, azimuthPan)
      val byteSize = pcm.size * 2
      val attrs = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()
      val format = AudioFormat.Builder()
        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
        .setSampleRate(SpatialAudioSynthesizer.SAMPLE_RATE_HZ)
        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
        .build()
      track = AudioTrack.Builder()
        .setAudioAttributes(attrs)
        .setAudioFormat(format)
        .setBufferSizeInBytes(byteSize.coerceAtLeast(1024))
        .setTransferMode(AudioTrack.MODE_STATIC)
        .build()
      track.write(pcm, 0, pcm.size)
      track.play()
      // Sleep slightly past buffer duration so the static track finishes before release
      val durationMs = ((pcm.size / 2) * 1000L / SpatialAudioSynthesizer.SAMPLE_RATE_HZ) + 45L
      Thread.sleep(durationMs)
    } catch (_: Throwable) {
      // Headless JVM / Robolectric / muted audio device fallback: safely ignore
    } finally {
      runCatching {
        track?.stop()
        track?.release()
      }
    }
  }
}
