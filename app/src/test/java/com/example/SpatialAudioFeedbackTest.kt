package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.audio.SpatialAudioCue
import com.example.audio.SpatialAudioFeedback
import com.example.audio.SpatialAudioPreferences
import com.example.audio.SpatialAudioSynthesizer
import com.example.data.model.AccentColorKey
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.ui.screens.ProfileSettingsScreen
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialAccountBalancesPanelContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class SpatialAudioFeedbackTest {

  @get:Rule
  val composeRule = createComposeRule()

  private lateinit var context: Context

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    SpatialAudioPreferences.setEnabled(context, "user_a", true)
    SpatialAudioPreferences.setEnabled(context, "user_b", true)
    SpatialAudioPreferences.setEnabled(context, "local", true)
    SpatialAudioFeedback.setEnabled(true)
    SpatialAudioFeedback.clearHistoryForTest()
  }

  @Test
  fun azimuthFromScreenX_clampsAndHandlesInvalidInputs() {
    assertEquals(-0.85f, SpatialAudioSynthesizer.computeAzimuthFromScreenX(0f, 1000f), 0.001f)
    assertEquals(0f, SpatialAudioSynthesizer.computeAzimuthFromScreenX(500f, 1000f), 0.001f)
    assertEquals(0.85f, SpatialAudioSynthesizer.computeAzimuthFromScreenX(1000f, 1000f), 0.001f)
    assertEquals(0f, SpatialAudioSynthesizer.computeAzimuthFromScreenX(100f, 0f), 0.001f)
    assertEquals(0f, SpatialAudioSynthesizer.computeAzimuthFromScreenX(Float.NaN, 1000f), 0.001f)
    assertEquals(0f, SpatialAudioSynthesizer.computeAzimuthFromScreenX(200f, Float.POSITIVE_INFINITY), 0.001f)
  }

  @Test
  fun renderStereoPcm_pansLeftCenterAndRightForEveryCue() {
    SpatialAudioCue.entries.forEach { cue ->
      val pcm = SpatialAudioSynthesizer.renderStereoPcm(cue, azimuthPan = 0f)
      assertTrue("PCM for $cue should be non-empty", pcm.isNotEmpty())
      assertEquals("Stereo PCM must have even length", 0, pcm.size % 2)
      val (leftCenter, rightCenter) = channelRms(pcm)
      assertTrue("Center RMS should be > 0 for $cue", leftCenter > 10.0 && rightCenter > 10.0)
      assertEquals(leftCenter, rightCenter, leftCenter * 0.02)
    }

    val leftPcm = SpatialAudioSynthesizer.renderStereoPcm(SpatialAudioCue.CARD_SELECT, azimuthPan = -0.8f)
    val (lLeft, rLeft) = channelRms(leftPcm)
    assertTrue("Left pan must favor left channel ($lLeft vs $rLeft)", lLeft > rLeft * 3.0)

    val rightPcm = SpatialAudioSynthesizer.renderStereoPcm(SpatialAudioCue.CARD_SELECT, azimuthPan = 0.8f)
    val (lRight, rRight) = channelRms(rightPcm)
    assertTrue("Right pan must favor right channel ($rRight vs $lRight)", rRight > lRight * 3.0)
  }

  @Test
  fun preferences_persistPerUserIndependently() {
    assertTrue(SpatialAudioPreferences.isEnabled(context, "user_a"))
    assertTrue(SpatialAudioPreferences.isEnabled(context, "user_b"))

    SpatialAudioPreferences.setEnabled(context, "user_a", false)
    assertFalse(SpatialAudioPreferences.isEnabled(context, "user_a"))
    assertTrue(SpatialAudioPreferences.isEnabled(context, "user_b"))

    SpatialAudioFeedback.syncFromPreferences(context, "user_a")
    assertFalse(SpatialAudioFeedback.isEnabled())

    SpatialAudioFeedback.syncFromPreferences(context, "user_b")
    assertTrue(SpatialAudioFeedback.isEnabled())
  }

  @Test
  fun feedbackDispatcher_respectsMuteAndForcePlay() {
    SpatialAudioFeedback.setEnabled(false)
    SpatialAudioFeedback.play(SpatialAudioCue.TX_CONFIRM, azimuthPan = 0.4f)
    assertNull("Muted dispatcher should suppress normal cues", SpatialAudioFeedback.lastEvent.value)

    SpatialAudioFeedback.play(SpatialAudioCue.TX_CONFIRM, azimuthPan = 0.4f, forcePlay = true)
    val forcedEvent = SpatialAudioFeedback.lastEvent.value
    assertNotNull(forcedEvent)
    assertEquals(SpatialAudioCue.TX_CONFIRM, forcedEvent!!.cue)
    assertEquals(0.4f, forcedEvent.azimuthPan, 0.001f)
  }

  @Test
  fun profileSettings_muteTogglePersistsAndPreviewForcesCue() {
    composeRule.setContent {
      OistarsXrTheme {
        ProfileSettingsScreen(
          firebaseUser = null,
          profile = null,
          isSpatialUiEnabled = true,
          isContent3dEnabled = true,
          onSaveProfile = { _, _, _, _, _, _, _, _, _, _ -> },
          onSignOut = {},
        )
      }
    }

    composeRule.onNodeWithTag("profile_settings_list")
      .performScrollToNode(hasAnyDescendant(hasTestTag("spatial_audio_switch")))

    composeRule.onNodeWithTag("spatial_audio_switch").assertIsOn()
    composeRule.onNodeWithTag("spatial_audio_switch").performClick()
    composeRule.onNodeWithTag("spatial_audio_switch").assertIsOff()

    assertFalse(SpatialAudioPreferences.isEnabled(context, "local"))
    assertFalse(SpatialAudioFeedback.isEnabled())

    SpatialAudioFeedback.clearHistoryForTest()
    composeRule.onNodeWithTag("spatial_audio_preview_button").performClick()
    val previewEvent = SpatialAudioFeedback.lastEvent.value
    assertNotNull("Preview button should play even when muted", previewEvent)
    assertEquals(SpatialAudioCue.TX_CONFIRM, previewEvent!!.cue)
    assertEquals(0f, previewEvent.azimuthPan, 0.001f)
  }

  @Test
  fun xrBalancesPanel_cardTapDispatchesLeftPannedCardSelectCue() {
    val block = BankingBlock(
      id = "blk_ops",
      blockName = "Treasury Ops",
      blockType = BlockType.OPERATING.name,
      balanceCents = 420_000L,
      allocatedLimitCents = 1_000_000L,
      currency = CurrencyCode.EUR.name,
      accentColorKey = AccentColorKey.CYAN.name,
      status = BlockStatus.ACTIVE.name,
    )
    var selectedId: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        SpatialAccountBalancesPanelContent(
          blocks = listOf(block),
          defaultCurrency = CurrencyCode.EUR,
          selectedBlockId = null,
          onSelectBlock = { selectedId = it },
          onCreateBlock = {},
          onQuickTransaction = {},
        )
      }
    }

    composeRule.onNodeWithTag("xr_balance_block_blk_ops").performClick()
    assertEquals("blk_ops", selectedId)
    val event = SpatialAudioFeedback.lastEvent.value
    assertNotNull(event)
    assertEquals(SpatialAudioCue.CARD_SELECT, event!!.cue)
    assertEquals(-0.65f, event.azimuthPan, 0.001f)
  }

  private fun channelRms(interleavedStereo: ShortArray): Pair<Double, Double> {
    var leftSumSq = 0.0
    var rightSumSq = 0.0
    val frames = interleavedStereo.size / 2
    for (i in 0 until frames) {
      val l = interleavedStereo[i * 2].toDouble()
      val r = interleavedStereo[i * 2 + 1].toDouble()
      leftSumSq += l * l
      rightSumSq += r * r
    }
    return sqrt(leftSumSq / frames) to sqrt(rightSumSq / frames)
  }
}
