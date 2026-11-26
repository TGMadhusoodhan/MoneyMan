# MoneyMan

## MoneyMan 2.0 Android alpha

The Kotlin and Compose implementation lives in [`v2/`](v2/). It supports ledger accounts, transfers, budgets, Spaces and offline Insights. Insights includes a reporting calendar, cash-flow and category breakdowns, comparisons, forecasts and reviewed recurring candidates. See the [Insights methodology](docs/INSIGHTS_ENGINE.md) and [Phase 2 verification report](docs/development/PHASE_2_REPORT.md).

With JDK 17 and the Android SDK installed, run the following from the repository root.

```sh
cd v2
./gradlew :domain:jvmTest :data:jvmTest :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Gradle writes the debug APK to `v2/app/build/outputs/apk/debug/app-debug.apk`.

### Alpha 0.3 automation

Home → Automation inbox previews synthetic alerts. The sample flow uses USD and explicit review before recording a ledger entry. Live notification collection is disabled pending verified encrypted storage. [Automation workflow](docs/AUTOMATION_ENGINE.md)

### Alpha 0.3.1 security

Settings → Security & privacy provides optional Android authentication, capture controls, encrypted export, and backup validation. The currently mounted Room database remains plaintext. Replacement restore is gated pending encrypted migration verification. [Security status](docs/SECURITY.md) · [Phone checklist](docs/development/ALPHA_031_PHONE_CHECKLIST.md)

### Alpha 0.3.2 statements

Automation inbox → Import statement lets you preview local CSV and TSV files, reuse column mappings, and explicitly stage candidates for review. Live notification collection remains disabled. [Statement import](docs/STATEMENT_IMPORT.md)

### Alpha 0.3.2.1 blocker resolution

The branch adds an isolated Android encryption and Keystore probe, host migration tests, and full logical backup staging tests. Live ledger encryption remains gated on device verification. [Run the compatibility probe](docs/development/ALPHA_0321_BLOCKERS.md)

## Original Flutter application

A personal finance tracker built with Flutter. Track daily expenses, set a monthly budget, visualise spending by category, and manage a to-do list that can automatically log expenses when tasks are completed.

---

## Features

| Feature | Description |
|---|---|
| **Transaction log** | Add expenses with a title, amount, category tag, and date |
| **Budget tracker** | Set a monthly budget and see how much is remaining at a glance |
| **Period filter** | View transactions grouped by Day, Week, or Month |
| **Spending pie chart** | Monthly breakdown of spending by tag (Syncfusion Charts) |
| **To-do list** | Create tasks; checking one off prompts you to log the associated expense |
| **Offline storage** | All data stored locally with Hive — no account needed |
| **Splash screen** | Custom logo shown on launch |

---

## Screenshots

> Add screenshots to an `assets/screenshots/` folder and link them here.

---

## Tech Stack

- **Flutter** (Dart)
- **Hive** — lightweight, offline-first local database
- **Syncfusion Flutter Charts** — pie chart visualisation
- **intl** — date & number formatting

---

## Getting Started

### Prerequisites

- Flutter SDK `^3.5.4`
- Dart SDK `^3.5.4`

### Install dependencies

```bash
flutter pub get
```

### Run code generation (Hive adapters)

```bash
dart run build_runner build --delete-conflicting-outputs
```

### Run the app

```bash
flutter run
```

---

## Project Structure

```
lib/
├── main.dart                  # Entry point, splash screen, home screen
├── models/
│   ├── transaction.dart       # Transaction Hive model
│   ├── transaction.g.dart     # Generated Hive adapter
│   ├── todo.dart              # Todo Hive model
│   └── todo.g.dart            # Generated Hive adapter
└── widgets/
    ├── new_transaction.dart   # Bottom sheet to add a transaction
    ├── chart_screen.dart      # Chart page wrapper
    ├── transaction_chart.dart # Syncfusion pie chart by tag
    └── Todo_screen.dart       # To-do list UI
```

---

## How It Works

1. **Home screen** — lists transactions for the selected time period (Day/Week/Month), shows the monthly budget summary card, and lets you navigate to the chart or to-do screens.
2. **Add transaction** — tap the `+` FAB, fill in title, amount, tag, and date.
3. **Budget** — tap the `₹` icon in the app bar to set your monthly budget. The card on the home screen updates in real time.
4. **Chart** — tap the chart icon to see a pie chart of this month's spending broken down by tag.
5. **To-do** — tap the task icon to manage tasks. When you tick a task complete, you're prompted to record an expense for it (amount, tag, date), which is then added to the transaction log automatically.

---

## License

MIT
