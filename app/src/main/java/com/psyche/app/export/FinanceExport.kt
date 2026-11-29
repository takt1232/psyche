package com.psyche.app.export

import com.psyche.app.data.Account
import com.psyche.app.data.AccountType
import com.psyche.app.data.DebtTerms
import com.psyche.app.data.EntryRevision
import com.psyche.app.data.EntrySnapshot
import com.psyche.app.data.FinanceSnapshot
import com.psyche.app.data.LedgerEntry
import com.psyche.app.data.RecurringPayment
import com.psyche.app.data.TransactionType
import com.psyche.app.data.WorkEntry
import com.psyche.app.data.WorkPayout
import com.psyche.app.util.DebtMath
import com.psyche.app.util.DebtSummary
import com.psyche.app.util.LedgerMath
import com.psyche.app.util.Money
import com.psyche.app.util.PositionMath
import com.psyche.app.util.PositionSummary
import com.psyche.app.util.RecurringMath
import com.psyche.app.util.WorkMath
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArrayBuilder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * An inclusive local-day window. A row at 23:59 on [to] is inside the range,
 * and a row at 00:00 on the following day is not.
 */
data class ExportRange(
    val from: LocalDate,
    val to: LocalDate,
    val zone: ZoneId = ZoneId.systemDefault(),
) {
    init {
        require(!to.isBefore(from)) { "The end date cannot be before the start date." }
    }

    val startMillis: Long
        get() = from.atStartOfDay(zone).toInstant().toEpochMilli()

    val endMillisExclusive: Long
        get() = to.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun contains(epochMillis: Long): Boolean =
        epochMillis >= startMillis && epochMillis < endMillisExclusive

    fun suggestedFileName(): String = "psyche-export-$from-to-$to.json"
}

/**
 * Builds a single JSON document from a full snapshot and the append-only
 * revision log. Dated rows are filtered to [range]; every definition needed to
 * interpret them (accounts, categories, goals, debt terms, bills, settings) is
 * included in full. Money is written twice: exact integer centavos and a
 * human-readable peso string. Timestamps are written as ISO-8601 plus epoch
 * milliseconds.
 *
 * This file deliberately contains personal financial data. It is only ever
 * produced on-device and handed to the owner through the system file picker.
 */
object FinanceExport {

    const val SCHEMA = "psyche.export.v1"

    private val json: Json = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
        encodeDefaults = true
    }

    fun build(
        snapshot: FinanceSnapshot,
        revisions: List<EntryRevision>,
        range: ExportRange,
        generatedAt: Long = System.currentTimeMillis(),
    ): String {
        val zone = range.zone
        val allEntries = snapshot.entries
        val beforeStart = allEntries.filter { it.occurredAt < range.startMillis }
        val beforeEnd = allEntries.filter { it.occurredAt < range.endMillisExclusive }
        val rangeEntries = allEntries
            .filter { range.contains(it.occurredAt) }
            .sortedWith(compareBy({ it.occurredAt }, { it.id }))
        val rangeRevisions = revisions
            .filter { range.contains(it.changedAt) }
            .sortedWith(compareBy({ it.changedAt }, { it.id }))
        val rangeWork = snapshot.workEntries
            .filter { range.contains(it.startAt) }
            .sortedWith(compareBy({ it.startAt }, { it.id }))
        val rangePayouts = snapshot.workPayouts
            .filter { range.contains(it.paidAt) }
            .sortedWith(compareBy({ it.paidAt }, { it.id }))

        val openingBalances = LedgerMath.accountBalances(snapshot.accounts, beforeStart)
        val closingBalances = LedgerMath.accountBalances(snapshot.accounts, beforeEnd)
        val openingGoals = LedgerMath.goalProgress(snapshot.goals, beforeStart)
        val closingGoals = LedgerMath.goalProgress(snapshot.goals, beforeEnd)
        val openingPosition = PositionMath.summarize(
            accounts = snapshot.accounts,
            goals = snapshot.goals,
            entries = beforeStart,
            debtTerms = snapshot.debtTerms,
            today = range.from.minusDays(1),
            zone = zone,
        )
        val closingPosition = PositionMath.summarize(
            accounts = snapshot.accounts,
            goals = snapshot.goals,
            entries = beforeEnd,
            debtTerms = snapshot.debtTerms,
            today = range.to,
            zone = zone,
        )
        val openById = openingBalances.associateBy { it.account.id }
        val closeById = closingBalances.associateBy { it.account.id }
        val openGoalById = openingGoals.associateBy { it.goal.id }
        val closeGoalById = closingGoals.associateBy { it.goal.id }
        val accountNames = snapshot.accounts.associate { it.id to it.name }
        val accountTypes = snapshot.accounts.associate { it.id to it.type }
        val categoryNames = snapshot.categories.associate { it.id to it.name }
        val goalNames = snapshot.goals.associate { it.id to it.name }
        val termByAccount = snapshot.debtTerms.associateBy { it.accountId }

        val debtSummaries = snapshot.accounts
            .filter { it.isLiability || it.type.isReceivable }
            .map { account ->
                DebtMath.summarize(
                    account = account,
                    terms = termByAccount[account.id],
                    entries = beforeEnd,
                    today = range.to,
                    zone = zone,
                )
            }
        val debtByAccount = debtSummaries.associateBy { it.account.id }
        val billSummaries = snapshot.recurringPayments.associate { payment ->
            payment.id to RecurringMath.summarize(payment, range.to, zone)
        }
        val billPayments = rangeEntries
            .filter { it.recurringPaymentId != null }
            .groupBy { it.recurringPaymentId!! }

        val netAccountIds = snapshot.accounts
            .filterNot { it.type.isReceivable }
            .map { it.id }
            .toSet()
        val netGoalIds = snapshot.goals.map { it.id }.toSet()
        fun netEffect(entry: LedgerEntry): Long =
            PositionMath.netEffectCents(entry, netAccountIds, netGoalIds)

        val doc = buildJsonObject {
            put("schema", SCHEMA)
            put("currency", "PHP")
            put("unit", "cents")
            put("unitNote", "Every *Cents value is an integer number of centavos; 100 centavos = 1 Philippine peso.")
            put("timeZone", zone.id)
            put("generatedAt", iso(generatedAt, zone))
            put("generatedAtEpochMillis", generatedAt)
            put(
                "privacyNote",
                "Personal financial data generated on the device. It never leaves the phone unless the owner saves or shares this file.",
            )
            putJsonObject("dateRange") {
                put("from", range.from.toString())
                put("to", range.to.toString())
                put("inclusive", true)
                put("fromEpochMillis", range.startMillis)
                put("toEpochMillisExclusive", range.endMillisExclusive)
            }

            putJsonObject("summary") {
                put("entryCount", rangeEntries.size)
                put("revisionCount", rangeRevisions.size)
                put("workEntryCount", rangeWork.size)
                put("payoutCount", rangePayouts.size)
                money("income", rangeEntries.filter { it.type == TransactionType.INCOME }.sumOf { it.amountCents })
                money("expense", rangeEntries.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountCents })
                money("transfer", rangeEntries.filter { it.type == TransactionType.TRANSFER }.sumOf { it.totalCashCents })
                money("adjustment", rangeEntries.filter { it.type == TransactionType.ADJUSTMENT }.sumOf { it.amountCents })
                money("interestPaid", rangeEntries.sumOf { it.interestCents })
                money("netChange", rangeEntries.sumOf(::netEffect))
                money("billPayments", rangeEntries.filter { it.recurringPaymentId != null }.sumOf { it.amountCents })
                put("billPaymentCount", rangeEntries.count { it.recurringPaymentId != null })
                putJsonObject("work") {
                    put("entryCount", rangeWork.size)
                    put("durationMinutes", rangeWork.sumOf { WorkMath.durationMinutes(it) })
                    money("earned", rangeWork.sumOf { WorkMath.earnedCents(it) })
                    put("payoutCount", rangePayouts.size)
                    money("paid", rangePayouts.sumOf { it.totalCents })
                }
                putJsonArray("months") {
                    monthlyRollups(rangeEntries, zone, ::netEffect)
                }
            }

            putJsonObject("openingState") {
                put("asOf", range.from.toString())
                put("note", "Balances immediately before the first day of the range.")
                position(openingPosition, zone)
                putJsonArray("accounts") {
                    openingBalances.forEach { balance ->
                        add(
                            buildJsonObject {
                                put("id", balance.account.id)
                                put("name", balance.account.name)
                                put("type", balance.account.type.storage)
                                money("balance", balance.balanceCents)
                            },
                        )
                    }
                }
            }

            putJsonObject("closingState") {
                put("asOf", range.to.toString())
                put("note", "Balances after the last day of the range.")
                position(closingPosition, zone)
                putJsonArray("accounts") {
                    closingBalances.forEach { balance ->
                        add(
                            buildJsonObject {
                                put("id", balance.account.id)
                                put("name", balance.account.name)
                                put("type", balance.account.type.storage)
                                money("balance", balance.balanceCents)
                                money("outstanding", balance.outstandingCents)
                                money("availableCredit", balance.availableCreditCents)
                            },
                        )
                    }
                }
            }

            putJsonArray("accounts") {
                snapshot.accounts.forEach { account ->
                    add(accountJson(account, openById[account.id]?.balanceCents, closeById[account.id]?.balanceCents))
                }
            }

            putJsonArray("categories") {
                snapshot.categories.forEach { category ->
                    add(
                        buildJsonObject {
                            put("id", category.id)
                            put("name", category.name)
                            put("sortOrder", category.sortOrder)
                            put("archived", category.archived)
                        },
                    )
                }
            }

            putJsonArray("goals") {
                snapshot.goals.forEach { goal ->
                    val open = openGoalById[goal.id]
                    val close = closeGoalById[goal.id]
                    add(
                        buildJsonObject {
                            put("id", goal.id)
                            put("name", goal.name)
                            put("archived", goal.archived)
                            put("sortOrder", goal.sortOrder)
                            money("target", goal.targetCents)
                            money("savedAtStart", open?.savedCents ?: 0L)
                            money("savedAtEnd", close?.savedCents ?: 0L)
                            money("remainingAtEnd", close?.remainingCents ?: 0L)
                            put(
                                "progressAtEnd",
                                if (goal.targetCents <= 0) 0.0 else {
                                    ((close?.savedCents ?: 0L).toDouble() / goal.targetCents.toDouble())
                                        .coerceIn(0.0, 1.0)
                                },
                            )
                        },
                    )
                }
            }

            putJsonArray("debtTerms") {
                snapshot.debtTerms.forEach { terms ->
                    add(debtTermsJson(terms, debtByAccount[terms.accountId], accountNames, zone))
                }
            }

            putJsonArray("entries") {
                rangeEntries.forEach { entry ->
                    add(
                        entryJson(
                            entry = entry,
                            zone = zone,
                            accountNames = accountNames,
                            accountTypes = accountTypes,
                            categoryNames = categoryNames,
                            goalNames = goalNames,
                            netEffectCents = netEffect(entry),
                        ),
                    )
                }
            }

            putJsonArray("recurringBills") {
                snapshot.recurringPayments.forEach { bill ->
                    add(
                        billJson(
                            bill = bill,
                            zone = zone,
                            accountNames = accountNames,
                            categoryNames = categoryNames,
                            summary = billSummaries[bill.id],
                            payments = billPayments[bill.id].orEmpty(),
                        ),
                    )
                }
            }

            putJsonArray("workEntries") {
                rangeWork.forEach { entry -> add(workEntryJson(entry, zone)) }
            }

            putJsonArray("workPayouts") {
                rangePayouts.forEach { payout ->
                    add(
                        buildJsonObject {
                            put("id", payout.id)
                            put("paidAt", iso(payout.paidAt, zone))
                            put("paidAtEpochMillis", payout.paidAt)
                            put("paidOn", localDate(payout.paidAt, zone))
                            money("total", payout.totalCents)
                            put("accountId", payout.accountId)
                            put("accountName", accountNames[payout.accountId])
                            put("ledgerEntryId", payout.ledgerEntryId)
                            put("note", payout.note)
                            put("createdAt", iso(payout.createdAt, zone))
                            putJsonArray("workEntryIds") {
                                snapshot.workEntries
                                    .filter { it.payoutId == payout.id }
                                    .sortedWith(compareBy({ it.startAt }, { it.id }))
                                    .forEach { add(JsonPrimitive(it.id)) }
                            }
                        },
                    )
                }
            }

            putJsonArray("quickTransactions") {
                snapshot.quickTransactions.forEach { quick ->
                    add(
                        buildJsonObject {
                            put("id", quick.id)
                            put("label", quick.label)
                            put("type", quick.type.storage)
                            put("archived", quick.archived)
                            put("sortOrder", quick.sortOrder)
                            money("amount", quick.amountCents)
                            put("accountId", quick.accountId)
                            put("accountName", accountNames[quick.accountId])
                            put("categoryId", quick.categoryId)
                            put("categoryName", quick.categoryId?.let { categoryNames[it] })
                            put("note", quick.note)
                        },
                    )
                }
            }

            putJsonObject("settings") {
                putJsonObject("raw") {
                    snapshot.settings.let { settings ->
                        put("lastAccountId", settings.lastAccountId)
                        put("lastCategoryId", settings.lastCategoryId)
                        put("themeMode", settings.themeMode.storage)
                        put("billRemindersEnabled", settings.billRemindersEnabled)
                        put("billReminderDays", settings.billReminderDays)
                        put("billReminderHour", settings.billReminderHour)
                        put("billReminderMinute", settings.billReminderMinute)
                        put("workDayMinutes", settings.workDayMinutes)
                        money("workLastDayRate", settings.workLastDayRateCents ?: 0L)
                    }
                }
                put(
                    "note",
                    "Preference values. Several are UI state only (theme, last account) and do not describe money.",
                )
            }

            putJsonArray("revisions") {
                rangeRevisions.forEach { revision -> add(revisionJson(revision, zone)) }
            }

            putJsonObject("glossary") {
                put("type", "expense spends money; income adds money; transfer moves money between accounts, goals, or debt; adjustment is a reconciliation correction and its amount is signed.")
                put("netEffect", "Change in the owner's net position caused by the row. Transfers between owned accounts are neutral; only debt interest reduces net.")
                put("sourceAccountDelta", "Change applied to the source account's calculated balance. Negative means money left it.")
                put("outstanding", "Positive amount still owed on a liability at the end of the range.")
                put("interestPaid", "The fee portion of a debt payment. Only this part moves the net position.")
                put("relativeDates", "daysUntilNextDue, status, due7, due30, and overdue are measured from the end of the requested range, not from the day the file was generated.")
                put("archive", "Archived definitions stay in the file because past entries may reference them. They are excluded from active totals.")
            }
        }

        return json.encodeToString(JsonElement.serializer(), doc)
    }

    // ---- Section builders ----

    private fun accountJson(account: Account, openCents: Long?, closeCents: Long?) = buildJsonObject {
        put("id", account.id)
        put("name", account.name)
        put("type", account.type.storage)
        put("typeLabel", account.type.label)
        put("archived", account.archived)
        put("isDefault", account.isDefault)
        put("openingLocked", account.openingLocked)
        put("sortOrder", account.sortOrder)
        put("lastFour", account.lastFour)
        put("isLiability", account.isLiability)
        put("isLiquid", account.type.isLiquid)
        put("isReceivable", account.type.isReceivable)
        money("openingBalance", account.openingBalanceCents)
        money("creditLimit", account.creditLimitCents)
        money("balanceAtStart", openCents ?: 0L)
        money("balanceAtEnd", closeCents ?: 0L)
        val outstanding = if (account.isLiability && (closeCents ?: 0L) < 0L) -(closeCents ?: 0L) else 0L
        val available = if (account.isCredit) {
            (account.creditLimitCents + (closeCents ?: 0L)).coerceAtLeast(0L)
        } else {
            0L
        }
        money("outstandingAtEnd", outstanding)
        money("availableCreditAtEnd", available)
    }

    private fun debtTermsJson(
        terms: DebtTerms,
        summary: DebtSummary?,
        accountNames: Map<Long, String>,
        zone: ZoneId,
    ) = buildJsonObject {
        put("accountId", terms.accountId)
        put("accountName", accountNames[terms.accountId])
        put("originalPrincipalCents", terms.originalPrincipalCents)
        put("originalPrincipalPeso", Money.formatPeso(terms.originalPrincipalCents, dropZeroCents = false))
        put("annualRateBps", terms.annualRateBps)
        put("annualRatePercent", terms.annualRateBps / 100.0)
        put("interestMethod", terms.interestMethod.storage)
        put("interestMethodLabel", terms.interestMethod.label)
        put("termMonths", terms.termMonths)
        put("paymentsPerYear", terms.paymentsPerYear)
        put("counterparty", terms.counterparty)
        put("downPaymentCents", terms.downPaymentCents)
        put("downPaymentPeso", Money.formatPeso(terms.downPaymentCents, dropZeroCents = false))
        put("intervalCount", terms.intervalCount)
        put("intervalUnit", terms.intervalUnit.storage)
        put("hasSchedule", terms.hasSchedule)
        put("firstDueAt", iso(terms.firstDueAt, zone))
        put("firstDueAtEpochMillis", terms.firstDueAt)
        put("scheduleStartBalanceCents", terms.scheduleStartBalanceCents)
        put("scheduleStartBalancePeso", Money.formatPeso(terms.scheduleStartBalanceCents, dropZeroCents = false))
        put("scheduleStartAt", iso(terms.scheduleStartAt, zone))
        if (summary != null) {
            put("cadenceLabel", summary.cadenceLabel)
            put("balanceAtEndCents", summary.balanceCents)
            put("balanceAtEndPeso", Money.formatPeso(summary.balanceCents, dropZeroCents = false))
            put("installmentCents", summary.installmentCents)
            put("installmentPeso", Money.formatPeso(summary.installmentCents, dropZeroCents = false))
            put("nextDueAt", summary.nextDueAt?.let { iso(it, zone) })
            put("nextDueAtEpochMillis", summary.nextDueAt)
            put("paidCount", summary.paidCount)
            put("remainingCount", summary.remainingCount)
            put("interestToComeCents", summary.interestToComeCents)
            put("interestToComePeso", Money.formatPeso(summary.interestToComeCents, dropZeroCents = false))
            put("projectedPayoffAt", summary.projectedPayoffAt?.let { iso(it, zone) })
            put("overdue", summary.overdue)
            put("due7Cents", summary.due7Cents)
            put("due30Cents", summary.due30Cents)
            put("payoffProgress", summary.payoffProgress?.toDouble())
            putJsonArray("installments") {
                summary.installments.forEach { installment ->
                    add(
                        buildJsonObject {
                            put("index", installment.index)
                            put("dueAt", iso(installment.dueAt, zone))
                            put("dueAtEpochMillis", installment.dueAt)
                            put("status", installment.status.name)
                            put("paymentCents", installment.paymentCents)
                            put("paymentPeso", Money.formatPeso(installment.paymentCents, dropZeroCents = false))
                            put("principalCents", installment.principalCents)
                            put("principalPeso", Money.formatPeso(installment.principalCents, dropZeroCents = false))
                            put("interestCents", installment.interestCents)
                            put("interestPeso", Money.formatPeso(installment.interestCents, dropZeroCents = false))
                            put("balanceCents", installment.balanceCents)
                            put("balancePeso", Money.formatPeso(installment.balanceCents, dropZeroCents = false))
                        },
                    )
                }
            }
        }
    }

    private fun entryJson(
        entry: LedgerEntry,
        zone: ZoneId,
        accountNames: Map<Long, String>,
        accountTypes: Map<Long, AccountType>,
        categoryNames: Map<Long, String>,
        goalNames: Map<Long, String>,
        netEffectCents: Long,
    ) = buildJsonObject {
        put("id", entry.id)
        put("type", entry.type.storage)
        put("typeLabel", entry.type.label)
        put("occurredAt", iso(entry.occurredAt, zone))
        put("occurredAtEpochMillis", entry.occurredAt)
        put("occurredOn", localDate(entry.occurredAt, zone))
        put("createdAt", iso(entry.createdAt, zone))
        put("createdAtEpochMillis", entry.createdAt)
        money("amount", entry.amountCents)
        money("interest", entry.interestCents)
        money("totalCash", entry.totalCashCents)
        put("accountId", entry.accountId)
        put("accountName", accountNames[entry.accountId])
        put("accountType", accountTypes[entry.accountId]?.storage)
        put("transferAccountId", entry.transferAccountId)
        put("transferAccountName", entry.transferAccountId?.let { accountNames[it] })
        put("categoryId", entry.categoryId)
        put("categoryName", entry.categoryId?.let { categoryNames[it] })
        put("goalId", entry.goalId)
        put("goalName", entry.goalId?.let { goalNames[it] })
        put("fromGoalId", entry.fromGoalId)
        put("fromGoalName", entry.fromGoalId?.let { goalNames[it] })
        put("recurringPaymentId", entry.recurringPaymentId)
        put("recurringDueAt", entry.recurringDueAt?.let { iso(it, zone) })
        put("description", entry.description)
        put("needsAttention", entry.needsAttention)
        put("netEffectCents", netEffectCents)
        put("netEffectPeso", Money.formatPeso(netEffectCents, dropZeroCents = false))
        val sourceDelta = when (entry.type) {
            TransactionType.EXPENSE -> -entry.amountCents
            TransactionType.INCOME -> entry.amountCents
            TransactionType.ADJUSTMENT -> entry.amountCents
            TransactionType.TRANSFER -> if (entry.fromGoalId != null) {
                entry.amountCents
            } else {
                -(entry.amountCents + entry.interestCents)
            }
        }
        put("sourceAccountDeltaCents", sourceDelta)
        put("sourceAccountDeltaPeso", Money.formatPeso(sourceDelta, dropZeroCents = false))
    }

    private fun billJson(
        bill: RecurringPayment,
        zone: ZoneId,
        accountNames: Map<Long, String>,
        categoryNames: Map<Long, String>,
        summary: com.psyche.app.util.RecurringSummary?,
        payments: List<LedgerEntry>,
    ) = buildJsonObject {
        put("id", bill.id)
        put("name", bill.name)
        put("archived", bill.archived)
        put("sortOrder", bill.sortOrder)
        money("amount", bill.amountCents)
        put("accountId", bill.accountId)
        put("accountName", accountNames[bill.accountId])
        put("categoryId", bill.categoryId)
        put("categoryName", bill.categoryId?.let { categoryNames[it] })
        put("note", bill.note)
        put("intervalCount", bill.intervalCount)
        put("intervalUnit", bill.intervalUnit.storage)
        put("cadenceLabel", summary?.cadenceLabel ?: RecurringMath.cadenceLabel(bill))
        put("monthlyEquivalentCents", summary?.monthlyEquivalentCents ?: RecurringMath.monthlyEquivalentCents(bill))
        put("monthlyEquivalentPeso", Money.formatPeso(
            summary?.monthlyEquivalentCents ?: RecurringMath.monthlyEquivalentCents(bill),
            dropZeroCents = false,
        ))
        put("firstDueAt", iso(bill.firstDueAt, zone))
        put("firstDueAtEpochMillis", bill.firstDueAt)
        put("nextDueAt", iso(bill.nextDueAt, zone))
        put("nextDueAtEpochMillis", bill.nextDueAt)
        put("nextOccurrenceIndex", bill.nextOccurrenceIndex)
        put("lastPaidForDueAt", bill.lastPaidForDueAt?.let { iso(it, zone) })
        put("lastPaidAt", bill.lastPaidAt?.let { iso(it, zone) })
        put("daysUntilNextDue", summary?.daysUntil)
        put("status", summary?.status?.name)
        putJsonArray("paymentsInRange") {
            payments
                .sortedWith(compareBy({ it.occurredAt }, { it.id }))
                .forEach { entry ->
                    add(
                        buildJsonObject {
                            put("entryId", entry.id)
                            put("occurredAt", iso(entry.occurredAt, zone))
                            put("occurredAtEpochMillis", entry.occurredAt)
                            money("amount", entry.amountCents)
                        },
                    )
                }
        }
    }

    private fun workEntryJson(entry: WorkEntry, zone: ZoneId) = buildJsonObject {
        put("id", entry.id)
        put("client", entry.client)
        put("task", entry.task)
        put("startAt", iso(entry.startAt, zone))
        put("startAtEpochMillis", entry.startAt)
        put("endAt", iso(entry.endAt, zone))
        put("endAtEpochMillis", entry.endAt)
        put("date", localDate(entry.startAt, zone))
        put("durationMinutes", WorkMath.durationMinutes(entry))
        put("dayMinutes", entry.dayMinutes)
        money("dayRate", entry.dayRateCents)
        money("hourlyRate", WorkMath.hourlyRateCents(entry.dayRateCents, entry.dayMinutes))
        money("earned", WorkMath.earnedCents(entry))
        put("payoutId", entry.payoutId)
        put("paid", entry.isPaid)
        put("createdAt", iso(entry.createdAt, zone))
    }

    private fun revisionJson(revision: EntryRevision, zone: ZoneId) = buildJsonObject {
        put("id", revision.id)
        put("entryId", revision.entryId)
        put("action", revision.action.storage)
        put("reason", revision.reason)
        put("changedAt", iso(revision.changedAt, zone))
        put("changedAtEpochMillis", revision.changedAt)
        put("before", revision.before?.let { snapshotJson(it, zone) } ?: JsonNull)
        put("after", revision.after?.let { snapshotJson(it, zone) } ?: JsonNull)
    }

    private fun snapshotJson(snapshot: EntrySnapshot, zone: ZoneId) = buildJsonObject {
        put("type", snapshot.type.storage)
        money("amount", snapshot.amountCents)
        money("interest", snapshot.interestCents)
        put("accountId", snapshot.accountId)
        put("transferAccountId", snapshot.transferAccountId)
        put("categoryId", snapshot.categoryId)
        put("goalId", snapshot.goalId)
        put("fromGoalId", snapshot.fromGoalId)
        put("description", snapshot.description)
        put("occurredAt", iso(snapshot.occurredAt, zone))
        put("occurredAtEpochMillis", snapshot.occurredAt)
    }

    private fun JsonObjectBuilder.position(position: PositionSummary, zone: ZoneId) {
        putJsonObject("position") {
            money("net", position.netCents)
            money("money", position.moneyCents)
            money("cash", position.cashCents)
            money("savings", position.savingsCents)
            money("owed", position.owedCents)
            money("cardOwed", position.cardOwedCents)
            money("debtOwed", position.debtOwedCents)
            money("receivable", position.receivableCents)
            money("creditLimit", position.creditLimitCents)
            money("availableCredit", position.availableCreditCents)
            money("due7", position.due7Cents)
            money("due30", position.due30Cents)
            put("shortfallCents", position.shortfallCents)
            put("shortfallPeso", Money.formatPeso(position.shortfallCents, dropZeroCents = false))
            put("coveragePercent", position.coveragePercent)
            put("status", position.status.label)
            put("accountCount", position.accountCount)
            put("creditAccountCount", position.creditAccountCount)
            put("debtCount", position.debtCount)
            put("receivableCount", position.receivableCount)
            put("nextDueAt", position.nextDueAt?.let { iso(it, zone) })
            put("nextDueAtEpochMillis", position.nextDueAt)
            put("lastEntryAt", position.lastEntryAt?.let { iso(it, zone) })
            put("snapshotRef", position.snapshotRef)
        }
    }

    private fun JsonArrayBuilder.monthlyRollups(
        entries: List<LedgerEntry>,
        zone: ZoneId,
        netEffect: (LedgerEntry) -> Long,
    ) {
        entries
            .groupBy { YearMonth.from(Instant.ofEpochMilli(it.occurredAt).atZone(zone)) }
            .toSortedMap()
            .forEach { (month, monthEntries) ->
                add(
                    buildJsonObject {
                        put("month", month.toString())
                        put("entryCount", monthEntries.size)
                        money("income", monthEntries.filter { it.type == TransactionType.INCOME }.sumOf { it.amountCents })
                        money("expense", monthEntries.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amountCents })
                        money("transfer", monthEntries.filter { it.type == TransactionType.TRANSFER }.sumOf { it.totalCashCents })
                        money("adjustment", monthEntries.filter { it.type == TransactionType.ADJUSTMENT }.sumOf { it.amountCents })
                        money("interestPaid", monthEntries.sumOf { it.interestCents })
                        money("netChange", monthEntries.sumOf(netEffect))
                    },
                )
            }
    }

    // ---- Small helpers ----

    private fun JsonObjectBuilder.money(name: String, cents: Long) {
        put("${name}Cents", cents)
        put("${name}Peso", Money.formatPeso(cents, dropZeroCents = false))
    }

    private fun iso(epochMillis: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(epochMillis)
            .atZone(zone)
            .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private fun localDate(epochMillis: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate().toString()

    private val TransactionType.label: String
        get() = when (this) {
            TransactionType.EXPENSE -> "Expense"
            TransactionType.INCOME -> "Income"
            TransactionType.TRANSFER -> "Transfer"
            TransactionType.ADJUSTMENT -> "Adjustment"
        }
}
