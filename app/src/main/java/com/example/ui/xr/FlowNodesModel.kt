package com.example.ui.xr

import com.example.data.model.BankTransaction
import com.example.data.model.BankingBlock
import com.example.data.model.PayoutDestination
import com.example.data.model.TransactionStatus
import com.example.data.model.TransactionType
import com.example.data.network.StripeAnalyticsResponse
import kotlin.math.abs

enum class FlowNodeKind(val label: String) {
  REVENUE_SOURCE("Revenue Source"),
  VAULT_CORE("Treasury Core"),
  PAYOUT_RAIL("Payout Rail"),
  FEE_SINK("Processing Fees"),
}

data class FlowNodeSummary(
  val id: String,
  val label: String,
  val subtitle: String,
  val kind: FlowNodeKind,
  val volumeCents: Long,
  val feeCents: Long = 0L,
  val transactionCount: Int,
  val currency: String,
  val destinationId: String? = null,
  val isLiveStripe: Boolean = false,
)

data class FlowEdge(
  val fromNodeId: String,
  val toNodeId: String,
  val amountCents: Long,
  val label: String,
  val isInflow: Boolean,
  val isFee: Boolean = false,
)

data class FlowGraphModel(
  val nodes: List<FlowNodeSummary>,
  val edges: List<FlowEdge>,
  val totalInflowCents: Long,
  val totalOutflowCents: Long,
  val totalFeeCents: Long,
  val netFlowCents: Long,
)

/**
 * Pure Kotlin builder that aggregates vault blocks, payout destinations, ledger
 * transactions, and optional live Stripe analytics into typed 3D flow nodes and arcs.
 */
fun buildFlowGraphModel(
  blocks: List<BankingBlock>,
  destinations: List<PayoutDestination>,
  transactions: List<BankTransaction>,
  defaultCurrency: String,
  stripeAnalytics: StripeAnalyticsResponse? = null,
): FlowGraphModel {
  val nodes = mutableListOf<FlowNodeSummary>()
  val edges = mutableListOf<FlowEdge>()

  val activeTx = transactions.filter { it.statusEnum != TransactionStatus.CANCELLED }
  val ledgerDeposits = activeTx.filter { it.txTypeEnum == TransactionType.DEPOSIT }
  val ledgerPayouts = activeTx.filter {
    it.txTypeEnum == TransactionType.PAYOUT || it.txTypeEnum == TransactionType.BILLING_SETTLEMENT
  }

  val totalBlockBalance = blocks.sumOf { it.balanceCents }
  val ledgerDepositTotal = ledgerDeposits.sumOf { it.amountCents }
  val ledgerPayoutTotal = ledgerPayouts.sumOf { it.amountCents }

  // 1. Revenue source nodes (Live Stripe charges if available, plus ledger inflows)
  if (stripeAnalytics != null && (stripeAnalytics.grossRevenueCents > 0L || stripeAnalytics.chargeCount > 0)) {
    val stripeGross = stripeAnalytics.grossRevenueCents
    nodes += FlowNodeSummary(
      id = "flow_stripe_revenue",
      label = "Stripe Revenue",
      subtitle = "Oistars Webshopbrands • ${stripeAnalytics.succeededChargeCount}/${stripeAnalytics.chargeCount} paid",
      kind = FlowNodeKind.REVENUE_SOURCE,
      volumeCents = stripeGross,
      feeCents = stripeAnalytics.totalFeesCents,
      transactionCount = stripeAnalytics.chargeCount,
      currency = stripeAnalytics.currency.ifBlank { defaultCurrency }.uppercase(),
      isLiveStripe = true,
    )
    edges += FlowEdge(
      fromNodeId = "flow_stripe_revenue",
      toNodeId = "flow_vault_core",
      amountCents = stripeAnalytics.netRevenueCents.coerceAtLeast(0L),
      label = "Stripe Net",
      isInflow = true,
    )
  }

  if (ledgerDepositTotal > 0L || stripeAnalytics == null) {
    nodes += FlowNodeSummary(
      id = "flow_ledger_inflow",
      label = "Vault Inflows",
      subtitle = "${ledgerDeposits.size} posted deposit(s)",
      kind = FlowNodeKind.REVENUE_SOURCE,
      volumeCents = ledgerDepositTotal,
      transactionCount = ledgerDeposits.size,
      currency = defaultCurrency,
    )
    if (ledgerDepositTotal > 0L) {
      edges += FlowEdge(
        fromNodeId = "flow_ledger_inflow",
        toNodeId = "flow_vault_core",
        amountCents = ledgerDepositTotal,
        label = "Deposits",
        isInflow = true,
      )
    }
  }

  // 2. Central Vault Core node
  nodes += FlowNodeSummary(
    id = "flow_vault_core",
    label = "Oistars Core",
    subtitle = "${blocks.size} active block(s)",
    kind = FlowNodeKind.VAULT_CORE,
    volumeCents = totalBlockBalance,
    transactionCount = activeTx.size,
    currency = defaultCurrency,
  )

  // 3. Payout rail nodes (up to 3 top destinations, or fallback summary)
  val payoutsByDest = ledgerPayouts.groupBy { it.destinationId.orEmpty() }
  val rankedDestinations = destinations
    .map { dest ->
      val matching = payoutsByDest[dest.id].orEmpty()
      Triple(dest, matching.sumOf { it.amountCents }, matching.size)
    }
    .sortedByDescending { it.second }
    .take(3)

  if (rankedDestinations.isNotEmpty()) {
    rankedDestinations.forEach { (dest, amountCents, count) ->
      val nodeId = "flow_dest_${dest.id}"
      val targetLabel = dest.routingHint?.takeIf { it.isNotBlank() } ?: "•••• ${dest.accountLast4}"
      nodes += FlowNodeSummary(
        id = nodeId,
        label = dest.label.take(18),
        subtitle = "${dest.railEnum.label} • $targetLabel",
        kind = FlowNodeKind.PAYOUT_RAIL,
        volumeCents = amountCents,
        transactionCount = count,
        currency = dest.currency.ifBlank { defaultCurrency },
        destinationId = dest.id,
      )
      edges += FlowEdge(
        fromNodeId = "flow_vault_core",
        toNodeId = nodeId,
        amountCents = amountCents,
        label = dest.railEnum.label,
        isInflow = false,
      )
    }
  } else {
    nodes += FlowNodeSummary(
      id = "flow_payout_general",
      label = "Payout Rails",
      subtitle = "${ledgerPayouts.size} settlement(s)",
      kind = FlowNodeKind.PAYOUT_RAIL,
      volumeCents = ledgerPayoutTotal,
      transactionCount = ledgerPayouts.size,
      currency = defaultCurrency,
    )
    if (ledgerPayoutTotal > 0L) {
      edges += FlowEdge(
        fromNodeId = "flow_vault_core",
        toNodeId = "flow_payout_general",
        amountCents = ledgerPayoutTotal,
        label = "Payouts",
        isInflow = false,
      )
    }
  }

  // 4. Processing fee sink node (Stripe fees + refunds)
  val stripeFees = stripeAnalytics?.totalFeesCents ?: 0L
  val stripeRefunds = stripeAnalytics?.totalRefundedCents ?: 0L
  val totalFeeVolume = stripeFees + stripeRefunds
  if (stripeAnalytics != null && totalFeeVolume > 0L) {
    val feeSubtitle = buildString {
      append("%.2f%% eff. fee".format(stripeAnalytics.effectiveFeePercent))
      if (stripeRefunds > 0L) append(" • refunds included")
    }
    nodes += FlowNodeSummary(
      id = "flow_fee_sink",
      label = "Fees & Refunds",
      subtitle = feeSubtitle,
      kind = FlowNodeKind.FEE_SINK,
      volumeCents = totalFeeVolume,
      feeCents = stripeFees,
      transactionCount = stripeAnalytics.succeededChargeCount,
      currency = stripeAnalytics.currency.ifBlank { defaultCurrency }.uppercase(),
      isLiveStripe = true,
    )
    edges += FlowEdge(
      fromNodeId = "flow_stripe_revenue",
      toNodeId = "flow_fee_sink",
      amountCents = totalFeeVolume,
      label = "Fees",
      isInflow = false,
      isFee = true,
    )
  }

  val totalInflow = ledgerDepositTotal + (stripeAnalytics?.grossRevenueCents ?: 0L)
  val totalOutflow = ledgerPayoutTotal + (stripeAnalytics?.totalPayoutsCents ?: 0L)
  val netFlow = totalInflow - totalOutflow - abs(stripeFees)

  return FlowGraphModel(
    nodes = nodes,
    edges = edges,
    totalInflowCents = totalInflow,
    totalOutflowCents = totalOutflow,
    totalFeeCents = stripeFees,
    netFlowCents = netFlow,
  )
}
