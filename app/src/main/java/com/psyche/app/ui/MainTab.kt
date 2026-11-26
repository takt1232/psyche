package com.psyche.app.ui

import androidx.annotation.DrawableRes
import com.psyche.app.R

enum class MainTab(
    val label: String,
    @DrawableRes val icon: Int,
    val inBottomBar: Boolean = true,
) {
    HOME("Home", R.drawable.ic_home),
    ACTIVITY("Activity", R.drawable.ic_activity),
    BILLS("Bills", R.drawable.ic_bills),
    ACCOUNTS("Accounts", R.drawable.ic_accounts),
    DEBTS("Debts", R.drawable.ic_debts),
    WORK("DTR", R.drawable.ic_work, inBottomBar = false);

    companion object {
        val bottomTabs: List<MainTab> get() = entries.filter { it.inBottomBar }
    }
}
