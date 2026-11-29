package com.psyche.app.data

import com.google.common.truth.Truth.assertThat
import io.mockk.coEvery
import io.mockk.mockk
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Test

class FinanceRepositoryExportTest {

    private val zone = ZoneId.of("Asia/Manila")

    private fun at(month: Int, day: Int): Long =
        LocalDateTime.of(2026, month, day, 12, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun `export reads every table and filters dated rows`() = runTest {
        val dao = mockk<FinanceDao>(relaxed = true)
        val workDao = mockk<WorkDao>(relaxed = true)
        val account = AccountEntity(
            id = 1,
            name = "Cash",
            type = "cash",
            openingBalanceCents = 50_000,
            creditLimitCents = 0,
            lastFour = null,
            sortOrder = 0,
            archived = false,
            isDefault = true,
        )
        coEvery { dao.allAccounts() } returns listOf(account)
        coEvery { dao.allCategories() } returns emptyList()
        coEvery { dao.allEntries() } returns listOf(
            LedgerEntryEntity(
                id = 1,
                type = "expense",
                amountCents = 1_000,
                accountId = 1,
                categoryId = null,
                transferAccountId = null,
                goalId = null,
                description = "Inside",
                occurredAt = at(1, 15),
                createdAt = at(1, 15),
                needsAttention = false,
            ),
            LedgerEntryEntity(
                id = 2,
                type = "expense",
                amountCents = 2_000,
                accountId = 1,
                categoryId = null,
                transferAccountId = null,
                goalId = null,
                description = "Outside",
                occurredAt = at(2, 15),
                createdAt = at(2, 15),
                needsAttention = false,
            ),
        )
        coEvery { dao.allGoals() } returns emptyList()
        coEvery { dao.allQuickTransactions() } returns emptyList()
        coEvery { dao.allRecurringPayments() } returns emptyList()
        coEvery { dao.allDebtTerms() } returns emptyList()
        coEvery { dao.allSettings() } returns listOf(SettingEntity("theme_mode", "dark"))
        coEvery { dao.allRevisions() } returns emptyList()
        coEvery { workDao.allWorkEntries() } returns listOf(
            WorkEntryEntity(
                id = 1,
                client = "Studio",
                task = "Edit",
                startAt = at(1, 10),
                endAt = at(1, 10) + 4 * 60 * 60 * 1_000L,
                dayRateCents = 80_000,
                dayMinutes = 480,
                createdAt = at(1, 10),
            ),
            WorkEntryEntity(
                id = 2,
                client = "Studio",
                task = "Edit",
                startAt = at(3, 10),
                endAt = at(3, 10) + 4 * 60 * 60 * 1_000L,
                dayRateCents = 80_000,
                dayMinutes = 480,
                createdAt = at(3, 10),
            ),
        )
        coEvery { workDao.allWorkPayouts() } returns emptyList()

        val repository = FinanceRepository(dao = dao, workDao = workDao, now = { at(3, 1) })
        val document = Json.parseToJsonElement(
            repository.exportJson(
                from = LocalDate.of(2026, 1, 1),
                to = LocalDate.of(2026, 1, 31),
                zone = zone,
            ),
        ).jsonObject

        assertThat(document["schema"]!!.jsonPrimitive.content).isEqualTo("psyche.export.v1")
        assertThat(document["accounts"]!!.jsonArray).hasSize(1)
        val entries = document["entries"]!!.jsonArray.map { it.jsonObject }
        assertThat(entries.map { it["id"]!!.jsonPrimitive.long }).containsExactly(1L)
        assertThat(document["workEntries"]!!.jsonArray).hasSize(1)
        val settings = document["settings"]!!.jsonObject["raw"]!!.jsonObject
        assertThat(settings["themeMode"]!!.jsonPrimitive.content).isEqualTo("dark")
        assertThat(document["dateRange"]!!.jsonObject["to"]!!.jsonPrimitive.content)
            .isEqualTo("2026-01-31")
    }
}
