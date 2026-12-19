package com.example

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.model.AccentColorKey
import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.BlockStatus
import com.example.data.model.BlockType
import com.example.data.model.CurrencyCode
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.ui.screens.SpatialVaultScreen
import com.example.ui.state.UiState
import com.example.ui.theme.OistarsXrTheme
import com.example.ui.xr.SpatialFinancialGraphsPanelContent
import com.example.ui.xr.SpatialVaultGrowth3DView
import com.example.ui.xr.TrendTimeWindow
import com.example.ui.xr.VaultGrowthTimeframe
import com.example.ui.xr.XrGraphLens
import com.example.ui.xr.buildVaultGrowthDataset
import com.google.firebase.Timestamp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h900dp")
class SpatialVaultGrowth3DTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val sampleBlocks = listOf(
    BankingBlock(
      id = "blk_ops",
      blockName = "Treasury Operating",
      blockType = BlockType.OPERATING.name,
      balanceCents = 750_000L,
      allocatedLimitCents = 1_000_000L,
      currency = "EUR",
      accentColorKey = AccentColorKey.CYAN.name,
      status = BlockStatus.ACTIVE.name,
    ),
    BankingBlock(
      id = "blk_reserve",
      blockName = "Tax Escrow Vault",
      blockType = BlockType.PAYOUT_RESERVE.name,
      balanceCents = 250_000L,
      allocatedLimitCents = 500_000L,
      currency = "EUR",
      accentColorKey = AccentColorKey.GOLD.name,
      status = BlockStatus.LOCKED.name,
    ),
  )

  private fun txAtDaysAgo(
    id: String,
    title: String,
    type: TransactionType,
    amountCents: Long,
    daysAgo: Long,
    nowMs: Long,
    status: TransactionStatus = TransactionStatus.COMPLETED,
  ): BankTransaction {
    val ts = Timestamp(Date(nowMs - daysAgo * 86_400_000L))
    return BankTransaction(
      id = id,
      title = title,
      txType = type.name,
      amountCents = amountCents,
      currency = "EUR",
      category = "Treasury",
      status = status.name,
      createdAt = ts,
    )
  }

  @Test
  fun `buildVaultGrowthDataset reconstructs balances accurately excluding cancelled and neutral transfers`() {
    val nowMs = 1_760_000_000_000L
    val txs = listOf(
      txAtDaysAgo("tx1", "Client Settlement", TransactionType.DEPOSIT, 400_000L, 1, nowMs),
      txAtDaysAgo("tx2", "Supplier Wire", TransactionType.PAYOUT, 100_000L, 0, nowMs),
      txAtDaysAgo("tx3", "Cloud Billing", TransactionType.BILLING_SETTLEMENT, 50_000L, 0, nowMs),
      txAtDaysAgo("tx4", "Internal Move", TransactionType.BLOCK_TRANSFER, 999_000L, 0, nowMs),
      txAtDaysAgo("tx5", "Cancelled Payout", TransactionType.PAYOUT, 500_000L, 0, nowMs, TransactionStatus.CANCELLED),
    )

    val dataset = buildVaultGrowthDataset(
      blocks = sampleBlocks,
      transactions = txs,
      timeframe = VaultGrowthTimeframe.DAYS_7,
      nowMs = nowMs,
    )

    assertEquals(1_000_000L, dataset.totalBalanceCents)
    assertEquals(1_500_000L, dataset.totalCapacityCents)
    assertEquals(66.67f, dataset.overallUtilizationPercent, 0.2f)
    assertTrue(dataset.hasBlocks)
    assertTrue(dataset.hasRealTransactions)
    assertEquals(VaultGrowthTimeframe.DAYS_7.targetBuckets, dataset.points.size)
    assertEquals(1_000_000L, dataset.points.last().balanceCents)

    // Net change across recent deposits (+400k) and payouts/billing (-150k) = +250k
    // Start balance before those flows should be 750k (1_000_000 - 250_000)
    assertEquals(750_000L, dataset.startBalanceCents)
    assertEquals(250_000L, dataset.periodDeltaCents)
    assertEquals(33.33f, dataset.periodGrowthPercent, 0.2f)

    // Block share percentages add up to 100%
    assertEquals(75f, dataset.blockMetrics.first { it.block.id == "blk_ops" }.sharePercent, 0.01f)
    assertEquals(25f, dataset.blockMetrics.first { it.block.id == "blk_reserve" }.sharePercent, 0.01f)
    assertEquals(75f, dataset.blockMetrics.first { it.block.id == "blk_ops" }.utilizationPercent, 0.01f)
    assertEquals(50f, dataset.blockMetrics.first { it.block.id == "blk_reserve" }.utilizationPercent, 0.01f)

    // Forecast checkpoints are present and flagged projected
    assertEquals(2, dataset.projectedPoints.size)
    assertTrue(dataset.projectedPoints.all { it.isProjected })
    assertTrue(dataset.points.none { it.isProjected })
  }

  @Test
  fun `buildVaultGrowthDataset handles empty blocks and transactions safely without NaN`() {
    val dataset = buildVaultGrowthDataset(
      blocks = emptyList(),
      transactions = emptyList(),
      timeframe = VaultGrowthTimeframe.ALL,
      nowMs = 1_760_000_000_000L,
    )

    assertEquals(0L, dataset.totalBalanceCents)
    assertEquals(0L, dataset.totalCapacityCents)
    assertFalse(dataset.hasBlocks)
    assertFalse(dataset.hasRealTransactions)
    assertFalse(dataset.overallUtilizationPercent.isNaN())
    assertFalse(dataset.periodGrowthPercent.isNaN())
    assertEquals(0f, dataset.periodGrowthPercent, 0.001f)
    assertTrue(dataset.projectedPoints.isEmpty())
    assertEquals(VaultGrowthTimeframe.ALL.targetBuckets, dataset.points.size)
  }

  @Test
  fun `SpatialVaultGrowth3DView supports mode timeframe forecast camera and block inspector controls`() {
    val nowMs = System.currentTimeMillis()
    val txs = listOf(
      txAtDaysAgo("tx_a", "Stripe Payout In", TransactionType.DEPOSIT, 320_000L, 4, nowMs),
      txAtDaysAgo("tx_b", "ING Settlement", TransactionType.PAYOUT, 90_000L, 2, nowMs),
    )
    var configuredBlockId: String? = null

    composeRule.setContent {
      OistarsXrTheme {
        Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
          SpatialVaultGrowth3DView(
            blocks = sampleBlocks,
            transactions = txs,
            defaultCurrency = CurrencyCode.EUR,
            selectedBlockId = "blk_ops",
            spatialGridEnabled = true,
            isSpatialSessionActive = true,
            onSelectBlock = {},
            onConfigureBlock = { configuredBlockId = it.id },
            onCreateBlock = {},
          )
        }
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_vault_growth_3d_view").assertIsDisplayed()
    composeRule.onNodeWithTag("vault_growth_kpi_strip").assertIsDisplayed()
    composeRule.onNodeWithTag("vault_growth_3d_canvas").assertIsDisplayed()
    composeRule.onNodeWithTag("vault_growth_timeline_slider").performScrollTo().assertIsDisplayed()

    // Switch inspection modes
    composeRule.onNodeWithTag("vault_growth_mode_balance_towers").performScrollTo().performClick()
    composeRule.onNodeWithTag("vault_growth_mode_growth_trajectory").performScrollTo().performClick()
    composeRule.onNodeWithTag("vault_growth_mode_hybrid").performScrollTo().performClick()

    // Toggle forecast and switch timeframes
    composeRule.onNodeWithTag("vault_growth_forecast_toggle").performScrollTo().performClick()
    composeRule.onNodeWithTag("vault_growth_tf_days_7").performScrollTo().performClick()
    composeRule.onNodeWithTag("vault_growth_tf_year_1").performScrollTo().performClick()
    composeRule.onNodeWithTag("vault_growth_tf_all").performScrollTo().performClick()

    // Camera controls
    composeRule.onNodeWithTag("vault_growth_zoom_in_button").performScrollTo().performClick()
    composeRule.onNodeWithTag("vault_growth_zoom_out_button").performScrollTo().performClick()
    composeRule.onNodeWithTag("vault_growth_reset_camera_button").performScrollTo().performClick()

    // Selected block inspector & configure button
    composeRule.onNodeWithTag("vault_growth_block_inspector").performScrollTo().assertIsDisplayed()
    composeRule.onNodeWithTag("vault_growth_configure_block_button").performScrollTo().performClick()
    assertEquals("blk_ops", configuredBlockId)
  }

  @Test
  fun `SpatialVaultGrowth3DView empty state exposes create first block CTA`() {
    var created = false

    composeRule.setContent {
      OistarsXrTheme {
        SpatialVaultGrowth3DView(
          blocks = emptyList(),
          transactions = emptyList(),
          defaultCurrency = CurrencyCode.EUR,
          selectedBlockId = null,
          spatialGridEnabled = true,
          isSpatialSessionActive = false,
          onSelectBlock = {},
          onCreateBlock = { created = true },
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("vault_growth_empty_create_block").assertIsDisplayed().performClick()
    assertTrue(created)
  }

  @Test
  fun `SpatialVaultScreen renders unified 3D cockpit and toggles layers`() {
    composeRule.setContent {
      OistarsXrTheme {
        SpatialVaultScreen(
          profile = null,
          blocksState = UiState.Success(sampleBlocks),
          destinations = emptyList(),
          transactions = emptyList(),
          selectedBlockId = null,
          isSpatialSessionActive = false,
          onSelectBlock = {},
          onOpenCreateBlock = {},
          onOpenEditBlock = {},
          onDeleteBlock = {},
          onQuickTransaction = {},
          onInitializeStarterVault = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_cockpit_3d_view").assertIsDisplayed()
    composeRule.onNodeWithTag("cockpit_layer_growth_curve").performScrollTo().performClick()
    composeRule.onNodeWithTag("cockpit_layer_cashflow_trends").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_cockpit_3d_canvas").assertIsDisplayed()
  }

  @Test
  fun `SpatialFinancialGraphsPanelContent switches to 3D Vault Growth lens`() {
    var lens by mutableStateOf(XrGraphLens.INCOME_EXPENSE)

    composeRule.setContent {
      OistarsXrTheme {
        SpatialFinancialGraphsPanelContent(
          activeLens = lens,
          blocks = sampleBlocks,
          destinations = emptyList(),
          transactions = emptyList(),
          defaultCurrency = CurrencyCode.EUR,
          selectedBlockId = null,
          selectedDestinationId = null,
          spatialGridEnabled = true,
          externalWindow = TrendTimeWindow.DAYS_7,
          onSelectLens = { lens = it },
          onSelectWindow = {},
          onSelectBlock = {},
          onSelectDestination = {},
          onInspectTransaction = {},
        )
      }
    }

    composeRule.waitForIdle()
    composeRule.onNodeWithTag("xr_graph_lens_vault_growth").performScrollTo().performClick()
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("spatial_vault_growth_3d_view").assertIsDisplayed()
  }
}
