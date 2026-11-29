# Psyche

A personal Android app with a local-only Finance Tracker built as a
**Balance Pass** and a live activity board. It is set up for command-line
development without Android Studio.

The finance module is the first Psyche feature. It is intentionally single-owner:
PHP / en-PH formatting, 12-hour time, no account system, no network permission,
and no analytics or cloud backup.

## What is in the build

- A live **net position** across active accounts, debts, and savings goals:
  `cash + savings + prepaid card balance − card outstanding − loan/BNPL/utang principal`.
- A signed net number that can be positive or negative, with **MONEY** and
  **OWED** beside it.
- A debt-coverage indicator: whether the money on hand could settle every
  active liability today, or how much is short.
- Calculated balances for every active account. Credit rows show the negative
  balance, outstanding amount, limit, and available credit.
- Cash, debit/e-wallet, and credit accounts, including credit limit and
  outstanding.
- A **Debts** tab for loans, BNPL/installments, informal utang, and money owed
  to you. It shows what is due in the next 7 and 30 days, a full amortization
  schedule, and payoff progress.
- A **Bills** tab for subscriptions and recurring payments: weekly, monthly,
  yearly, or a custom interval. A bill stores the amount, source account,
  category, and next due date; paying it logs a normal expense and advances one
  cycle. Bills do not count in net until paid, and nothing is charged
  automatically.
- A **Bills due** card on Home for anything overdue or due within seven days,
  with one-tap payment and undo. Optional daily local notifications summarise
  due bills; no network is used.
- Loan terms support reducing-balance, add-on/flat, and zero-interest methods.
  Only principal counts in `OWED`; future interest is a projection and is
  recorded as an expense when paid.
- Receivables are tracked but excluded from net until collected. Lending cash
  lowers liquid money; collecting it raises liquid money.
- Savings goals funded by transfers; goal money still counts in the net
  position.
- Expenses, income, and transfers in one local ledger.
- Card and debt payments are transfers for principal; interest is the only part
  of a payment that changes the net position.
- Archived accounts and debts are excluded from totals; their history stays in
  the record.
- A **Work Log (DTR)** module for day-rate work: date, start/end time, optional
  client, what you did, and the client's day rate. The app derives the hourly
  rate from a standard 8-hour day and prorates each shift; multiple shifts per
  day are supported. Daily and monthly earnings update automatically.
- **Receive salary** marks unpaid shifts paid, records one receipt, and logs the
  total as Finance income to the chosen cash/bank/e-wallet account. It can be
  undone from the notice or the salary history.
- **MORE** in the bottom bar opens the module menu (DTR now, future modules and
  Settings). DTR itself is a full screen with its own month switcher and FAB.
- Quick capture from the yellow FAB.
- A home-screen widget with the net position and up to four custom one-tap
  buttons.
- Custom one-tap transactions (label, amount, expense/income, account, category)
  that log instantly from the widget.
- Activity edit/delete with undo, month switching, filters, and a running net
  after each row.
- Expense categories as optional labels; there is no monthly cap or category
  allocation.
- System, light, or dark appearance in Settings; text size follows Android.
- Room persistence on the phone.
- Export everything for a chosen date range as one JSON file from
  Settings → **Data & privacy**; the content stays JSON even if the file is
  renamed.

The old journaling scaffold, in-memory repository, and budget/cap feature have
been removed.

## Debts

The Debts tab is the home for obligations that are not revolving cards:

- **Loans** (bank, salary, SSS, Pag-IBIG, car, mortgage) with a remaining
  balance, rate, term, and first due date.
- **Installments** (BNPL, Home Credit, phone/appliance plans) with a purchase
  amount, term, and zero or stated interest.
- **Informal utang** with a balance and optional counterparty or installment
  plan.
- **Owed to you** — money you lent. It is tracked but not counted in net, and
  it can carry an optional collection schedule.

Cards stay managed in Accounts, with a read-only summary row in Debts so the
total reconciles. A debt can be entered as an **already paying** plan, an
existing balance, a new purchase, or borrowed cash.

The **Already paying it** path is for a plan that started before you tracked it.
Enter the payment amount, number of payments, rhythm, first due date, payments
already made, and optional downpayment. The app computes the financed amount, the
remaining balance, and the next due date. For example, a phone at ₱2,357/month for
18 months with 11 payments made and a ₱10,000 downpayment becomes:

```
FINANCED    ₱42,426
PAID        ₱25,927  (11 of 18)
REMAINING   ₱16,499
NEXT DUE    14 Nov 2026
PURCHASE    ₱52,426
```

No past payments are posted again; the current balance and the plan terms carry
the history. If the plan is already tracked as a credit account (for example
Home Credit), select it under **Already tracked as** and the app converts that
account instead of creating a second debt.

Every schedule can use **Daily**, **Weekly**, **Monthly**, **Yearly**, or a
**Custom** interval measured in days, weeks, months, or years, matching the Bills
cadence picker. Interest is split by the chosen rhythm rather than assumed to be
monthly. Receivables use the same cadence for collections, and each unpaid row
can be tapped to open Collect with that period's amount filled in.

The schedule is a projection from the terms and actual payments. Only principal
is a liability. Interest is recorded when paid and lowers net; the schedule's
`INTEREST TO COME` is not part of `OWED`. Extra principal shortens the projected
payoff, and editing terms projects forward from today's balance without
rewriting past payments.

## Bills and subscriptions

The Bills tab is the home for repeating payments that are not debts:

- **Weekly**, **Monthly**, and **Yearly** presets, plus **Custom** for intervals
  such as every 2 weeks, every 3 months, or every 10 days.
- A bill stores a name, amount, source account, optional category, note, and
  anchor date. The next due date is derived from the anchor, so a bill on the
  31st returns to the 31st after February, and a leap-day bill returns on
  29 February.
- **PAY** logs a normal expense from the chosen account and advances exactly one
  cycle. **Pay a different amount** handles variable bills such as utilities.
  The snackbar undo removes the expense and restores the previous due date.
- **Skip this cycle** advances without logging money. **Skip missed** clears
  past cycles when a bill is more than one cycle overdue.
- Archived bills stop reminders and leave the due totals, but their paid entries
  stay in Activity.
- Bills are reminders and templates. They do not appear in `NET`, `OWED`, or the
  debt `DUE 7D` figure until an actual payment is logged.
- Settings → **Bills & reminders** controls the daily local notification, the
  lead time, and the reminder hour. Android 13+ asks for notification permission;
  without it, the in-app due states still work.

## Work log (DTR)

Open the work log from **MORE** in the bottom bar. It is a full module with its
own month switcher, day groups, and yellow FAB; it is deliberately not a sixth
permanent tab.

- An entry stores the date, start and end time, an optional client, what you
  did, and the client's **day rate**. Several entries can be logged for one day.
- The day rate is prorated across the standard work day. With the default
  8-hour day, a ₱540 day rate is ₱67.50/hour, so a 4-hour shift earns ₱270 and
  two 4-hour shifts earn ₱540 for the day.
- Settings → **Work log** sets the standard day (6, 8, 10, or 12 hours) for new
  entries. Every entry keeps the standard day it was saved with, so changing the
  setting never rewrites past pay.
- The screen totals the selected month's earnings and hours, groups entries by
  day, and shows the all-time unpaid amount. Overnight shifts are allowed and
  belong to their start date.
- **Receive salary** covers every unpaid shift up to today. Pick a cash, bank,
  or e-wallet account; the app records one normal Finance income entry, writes a
  salary receipt, and marks those shifts paid. The notice and the salary history
  can undo the receipt, which also removes the income entry and unlocks the
  shifts.
- Paid shifts are read-only until their receipt is reversed, keeping DTR and
  Finance in step.
- The More sheet is the home for future Psyche modules; Settings remains
  reachable there and from every top bar.

## One-tap widget

1. Open **Settings → One-tap actions** and add up to four presets.
2. Tap **Add widget** there, or long-press the home screen and open
   **Widgets → Psyche**.
3. Tap a preset on the widget to log it immediately. The widget reprints the
   net position and money/owed line; the new entry appears as the lit row when
   the app opens.

The widget uses the fixed dark Balance Pass palette so it stays legible on any
wallpaper. An expense preset the source account cannot cover is marked **LOW**
and turns danger-red; tapping it reports the exact shortfall instead of logging.
The repository still refuses the overdraw as the final guard. Credit presets
check available credit rather than cash, and income presets have no balance
check. Corrections and undo happen in Activity; a widget tap has no undo surface
of its own.

## Toolchain

| Tool | Version |
|---|---|
| JDK | 17 (Temurin 17.0.20.1) |
| Gradle | 9.6.0 (wrapper) |
| Android Gradle Plugin | 9.4.1 |
| Kotlin | 2.4.21 |
| Compose BOM | 2026.09.00 |
| Room | 2.8.5 |
| WorkManager | 2.10.5 |
| KSP | 2.3.12 |
| compileSdk | 37.0 |
| targetSdk | 36 |
| minSdk | 26 |

`compileSdkMinor = 0` is required because Android 17 ships as the `android-37.0`
platform package rather than a plain `android-37`.

## Build and install

Use the build helper from the project root:

```powershell
.\build.cmd -Build      # build the debug APK only
.\build.cmd -Install    # build and install on the connected phone
```

`-b` and `-i` are short aliases. `-Install` builds first, then installs
`app\build\outputs\apk\debug\app-debug.apk` with `adb install -r`; it does not
launch the app. Open the app yourself, or run:

```powershell
adb shell am start -n com.psyche.app/.MainActivity
```

If more than one device is connected, pass `-Serial <id>` (from `adb devices`):

```powershell
.\build.cmd -Install -Serial 192.168.1.50:41234
```

Wireless debugging on Android 11+ can expose an mDNS serial containing spaces,
such as `adb-... (2)._adb-tls-connect._tcp`. The build helper accepts that serial
as well.

The build helper checks `JAVA_HOME`, fails on a Gradle or `adb` error, and prints
the APK path and size after a successful build. `build.cmd` is a wrapper around
`build.ps1`, so it works from `cmd.exe`, PowerShell, or by double-clicking.

`adb install -r` preserves the Room database. To exercise the true first-run
experience (zero balance and the setup panel), clear app storage first:

```powershell
adb shell pm clear com.psyche.app
```

`adb install -r` is preferred over Gradle's `installDebug` task over wireless ADB:
ddmlib sometimes times out waiting for the device even though the APK installs fine.

## First run

1. Open the default Cash account and set its opening balance to the real cash
   you hold.
2. Optionally add a credit account and enter its current outstanding balance.
3. Add any loan, installment, or informal utang from the Debts tab. For a plan
   already in progress, use **Already paying it** and enter the payment amount,
   number of payments, rhythm, payments made, and downpayment.
4. Add categories only if you want labels on expenses.
5. Add subscriptions or recurring bills from the Bills tab, then set the
   reminder time in Settings if you want the daily notification.
6. Open **MORE → DTR** to log your first shift. Set the standard day in
   **Settings → Work log** if eight hours is not your normal full day.
7. Add goals or more accounts later from the Accounts tab.

No amounts are prefilled. The default Cash account starts at ₱0 and cannot be
archived. After setup, create one-tap actions in Settings (or the Home strip),
then add the Psyche widget from Settings or by long-pressing the home screen.
Widget taps log immediately; the FAB remains the fallback capture path.

## Data and privacy

- Database: `psyche-finance.db` in the app's private storage.
- No `INTERNET` permission.
- `android:allowBackup="false"` so the ledger is not sent to cloud backup.
- **Export data** builds one JSON document for an inclusive date range and
  hands it to the system file picker. Ledger entries, work shifts, salary
  receipts, and revisions are filtered to the range; accounts, categories,
  goals, bills, debt terms, one-tap actions, settings, and computed opening and
  closing balances are included in full so the file is self-contained. Nothing
  is uploaded, and the content is always JSON regardless of the chosen name.
- Uninstalling or clearing app data removes the ledger permanently.
- The widget is a launcher surface only. It reads the local Room ledger and logs
  through a manifest broadcast receiver; it does not add network access.
- Bill reminders are scheduled locally by WorkManager. The worker reads the same
  Room database, posts a local notification, and never uses the network.
- The version 1.1 database migration drops the retired budget and allocation
  tables. Accounts, entries, goals, one-tap actions, and settings are preserved.
- The version 1.4 database (schema v6) adds `debt_terms`,
  `ledger_entries.interestCents`, and `debt_terms.downPaymentCents`.
  Existing accounts, entries, goals, one-tap actions, and settings are preserved.
- The version 1.5 database (schema v7) adds `recurring_payments` and
  `ledger_entries.recurringPaymentId`. Existing data is preserved.
- The version 1.7 database (schema v9) adds `work_entries` and `work_payouts`
  for the DTR module. Existing accounts, entries, goals, bills, one-tap actions,
  and settings are preserved.

## Project structure

```
app/src/main/java/com/psyche/app/
├── MainActivity.kt
├── PsycheApplication.kt
├── data/
│   ├── FinanceDatabase.kt
│   ├── FinanceDao.kt
│   ├── FinanceEntities.kt
│   ├── FinanceModels.kt
│   ├── FinanceRepository.kt
│   ├── WorkDao.kt
│   ├── WorkEntities.kt
│   └── WorkModels.kt
├── export/
│   └── FinanceExport.kt
├── widget/
│   ├── QuickActionReceiver.kt
│   ├── QuickTransactionWidget.kt
│   └── QuickWidgetRenderer.kt
├── notifications/
│   ├── BillReminderNotifier.kt
│   ├── BillReminderScheduler.kt
│   └── BillReminderWorker.kt
├── ui/
│   ├── FinanceUiState.kt
│   ├── FinanceViewModel.kt
│   ├── PsycheApp.kt
│   ├── capture/
│   ├── components/
│   ├── screens/          (Home, Activity, Bills, Accounts, Debts, DTR)
│   ├── sheets/           (capture, bills, debts, settings, work)
│   └── theme/
└── util/
    ├── DebtMath.kt
    ├── Formats.kt
    ├── LedgerMath.kt
    ├── Money.kt
    ├── MonthMath.kt
    ├── PositionMath.kt
    ├── RecurringMath.kt
    └── WorkMath.kt
```

The visual system is documented in [DESIGN.md](DESIGN.md); the product truth is in
[PRODUCT.md](PRODUCT.md) and the build brief in
[FINANCE-TRACKER-BRIEF.md](FINANCE-TRACKER-BRIEF.md).

## Unit tests

The project has a JUnit 4 / Truth / Turbine / `kotlinx-coroutines-test` test
classpath.

- `PositionMathTest` covers net position, debt coverage, card and loan
  payments, receivables, goal contributions, negative net, and archived-account
  exclusion.
- `LedgerMathTest` covers the running net in the activity board.
- `DebtMathTest` covers zero-interest, reducing-balance, add-on, weekly, and
  custom-cadence schedules, interest projections, paid installments, receivable
  collections, due windows, overdue states, and an in-progress installment with
  11 of 18 payments made.
- `MonthMathTest` covers interest counting as spending while principal stays
  net-neutral.
- `MoneyTest` covers the everyday entry cap and the larger debt-principal cap.
- `FinanceRepositoryQuickTransactionTest` covers one-tap logging, the four-slot
  limit, and the account-archive guard.
- `FinanceRepositoryDebtTest` covers debt-payment splits, overpayment rejection,
  existing balances, BNPL purchases, borrowing, and lending.
- `RecurringMathTest` covers weekly, monthly, yearly, and custom cycles,
  month-end clamping, leap days, overdue counts, and monthly equivalents.
- `FinanceRepositoryRecurringTest` covers bill creation, linked payments,
  duplicate-payment rejection, undo, skipping, schedule-preserving edits, and
  account guards.
- `WorkMathTest` covers day-rate proration, the 8-hour standard day, partial
  shifts, different client rates, overnight work, rounding, day/month totals,
  unpaid work, and payout months.
- `FinanceRepositoryWorkTest` covers shift creation, salary receipt income,
  paid/unpaid transitions, salary undo, paid-shift locking, delete/restore, and
  the empty-unpaid guard.

```powershell
.\gradlew.bat testDebugUnitTest
```

## Wireless debugging (Android 11+)

1. Phone and laptop on the same Wi-Fi network. Turn off any VPN on the laptop.
2. On the phone: **Settings → System → Developer options → Wireless debugging**.
3. Tap **Pair device with pairing code** and note the IP, pairing port, and code.
4. On the laptop:

```powershell
adb pair <ip>:<pair-port>
# enter the 6-digit code

adb connect <ip>:<connect-port>   # different port, shown on the Wireless debugging screen
adb devices -l
```

The connect port changes when the screen locks or Wi-Fi reconnects. Re-read it
from the Wireless debugging screen, or run `adb mdns services`.

Once `adb devices -l` lists the phone, build and install with:

```powershell
.\build.cmd -Install
```

Run unit tests with `.\gradlew.bat testDebugUnitTest`; follow logs with
`adb logcat`.

## Notes

- The application ID is `com.psyche.app`. Change it before publishing if needed.
- The debug keystore is generated automatically on the first build at
  `%USERPROFILE%\.android\debug.keystore`.
- `gradle.properties` is tuned for a machine with roughly 6 GB of usable RAM:
  1.5 GB Gradle heap, 1 GB Kotlin daemon, two workers, no parallel builds.
