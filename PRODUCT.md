# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

A single person: the app's owner. Psyche is built for personal use only, tuned to one individual's life, preferences, and data. No other audience, accounts, sharing, or multi-user use has been established.

## Product Purpose

Psyche is a personal "virtual me": one place that brings the owner's finances, job, hobbies, and personal tracking together, with game-like progress (XP and levels) layered over real life. Success means the owner uses it day to day as a trusted, personalized record and control surface for their life. The first feature is a Finance Tracker; other areas follow.

## Positioning

A single-owner life hub that combines practical trackers with RPG-style progression. It is intentionally not a general-purpose journal, notes app, or multi-user finance product: its value comes from being built around one person's actual life and from connecting money, work, hobbies, and progress in one place.

## Operating Context

Used by the owner on their Android phone as a personal, everyday tool. The first workflow is tracking personal finances: income and expenses, account balances, card outstanding, loans, BNPL/installments, informal debt, receivables, savings goals, and cards such as ATM cards. The home surface answers one solvency question at a glance: **if every card, loan, and BNPL were paid today, would any liquid money be left?** A Work Log (DTR) module records day-rate work, prorates pay across a standard day, and can post a salary receipt into Finance. Hobbies and other life areas are future modules.

## Capabilities and Constraints

- Current build: Android app (Kotlin, Jetpack Compose, Material 3) with the Finance Tracker as its first module and a Work Log (DTR) module reached through the More menu. Finance includes a live Balance Pass, activity ledger, active cash/debit/credit accounts, a Debts tab for loans/installments/informal debt and receivables with daily, weekly, monthly, yearly, or custom installment schedules, a Bills tab for weekly/monthly/yearly/custom recurring subscriptions and payments with one-tap payment and optional local due reminders, savings goals, categories as expense labels, quick capture, and a home-screen widget with custom one-tap transactions. The Work Log records shifts with date, start/end time, optional client, task, and day rate; derives an hourly rate from a standard day; totals day/month earnings and hours; and marks unpaid work paid through a salary receipt that posts one income entry to a chosen liquid account.
- The Balance Pass shows a signed net position: active liquid money plus savings goals minus total card, loan, installment, and informal-debt principal. The same number can be positive or negative. Money and owed amounts sit beside it, with a debt-coverage indicator, a due-in-7-days line, and per-account calculated balances. Receivables are tracked separately and excluded from net until collected.
- Card and debt payments are transfers for principal: cash and the liability fall together, leaving net unchanged. Interest is an expense and is the only part of a payment that lowers net. Card purchases and installment purchases lower net; borrowing cash and contributing to goals do not.
- Recurring bills are templates and reminders, not liabilities. Paying one writes a normal expense and advances the cycle; unpaid bills are excluded from net and owed. Month-end anchors are preserved so a bill on the 31st does not drift after February.
- Only principal is owed. Future interest on a schedule is a projection shown as `INTEREST TO COME`, never part of `OWED`. Loan terms support reducing-balance, add-on/flat, and zero-interest methods; extra principal shortens the projected payoff.
- A plan already in progress can be entered from its payment amount, number of payments, payment rhythm, payments made, first due date, and downpayment. The app computes the financed amount and remaining balance, and can convert an existing credit account instead of creating a second debt. Receivables and informal debt can optionally carry the same schedule.
- Archived accounts, debts, and goals are closed only at a zero balance. A legacy archived balance still counts in totals, so closing an item can never hide money or debt. The record remains visible.
- The opening balance is an anchor, not a live field: it is fixed once the account has history. Corrections are posted as signed balance adjustments. Edits and deletes older than 24 hours require a reason and leave a revision; a bill payment is reversed from the bill so its due date stays correct.
- Persistence is a local Room database on the phone. The app has no network permission, analytics, cloud backup, or account system.
- The Work Log is standalone but can pay into Finance. A day rate is prorated across the standard day stored on the entry (default 8 hours, editable for new entries), so partial shifts earn partial pay. Multiple shifts per day are grouped into a day total. Receiving salary pays all unpaid work up to today, writes one income entry, and is undoable; a paid shift stays locked until its receipt is reversed.
- Confirmed product areas: Finance Tracker (current focus), Work Log (DTR), jobs, and hobbies. XP and levels are the confirmed gaming mechanic across the product.
- Finance Tracker scope: income and expenses; accounts and calculated balances; credit outstanding and limits; loans, BNPL/installments, informal debt, and receivables with schedules and due dates; savings goals; cards such as ATM/debit/credit cards as part of accounts; categories as optional expense labels. There is no monthly cap, category allocation, or budget pass. The working defaults are PHP, en-PH, and 12-hour time.
- No multi-user, social, or sharing requirements are established.
- Undecided: XP rules and progression design, how the modules connect, and release plans.

## Brand Commitments

The product name is Psyche. No other brand commitments, voice rules, or assets have been confirmed.

## Evidence on Hand

No real financial data, user testimonials, case studies, or brand assets beyond the current app build and launcher icon. Future work must not fabricate financial figures, users, or proof.

## Product Principles

1. Build for one person. Every decision serves the owner's actual life; avoid generic multi-user product complexity.
2. Make the first module genuinely useful. The Finance Tracker must stand on its own before the wider "virtual me" expands.
3. Let progress serve the data. XP and levels should encourage consistent use without distorting financial truth.
4. Keep money legible and trustworthy. The net position, account balances, debt principal, and interest split must be accurate and easy to scan.
5. Grow in modules. Leave clean room for jobs, hobbies, and DTR without compromising the current feature.
