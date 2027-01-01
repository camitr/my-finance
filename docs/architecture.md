# How My Finance works

For people who want to understand or change the code. To install or use the app, see the [README](../README.md).

GitHub draws the diagrams on this page from the text in this file, so edit them here when the code changes.

- [Overview](#overview)
- [From payment to entry](#from-payment-to-entry)
- [How the app chooses a suggestion](#how-the-app-chooses-a-suggestion)
- [Same payment, two messages](#same-payment-two-messages)
- [Data](#data)
- [Privacy and permissions](#privacy-and-permissions)
- [Releases](#releases)
- [Where to find things](#where-to-find-things)

## Overview

One Android app in Kotlin with Jetpack Compose. There is no server, and the app has no internet permission.

```mermaid
flowchart TB
    SMS["Bank SMS, and notifications<br/>of ticked apps"] --> CAP
    YOU["You"] <--> UI
    subgraph APP["My Finance, on the phone"]
        CAP["Capture and Detect<br/>find payments, ask about them"]
        UI["Screens<br/>Jetpack Compose"]
        VM["MainViewModel<br/>state of the screens"]
        DB[("Db and Model<br/>one SQLite file, read<br/>into a Snapshot")]
        UI <--> VM
        CAP <--> DB
        VM <--> DB
    end
    DB <--> BAK["Backup file"]
    DB --> WID["Home-screen widget"]
```

- `Capture` asks with a notification, and `Model` works out the suggestion in it.
- The database is read into one `Snapshot`, which never changes. Every change is written to the database, then a new `Snapshot` is loaded.
- All parts share one `Db`, and its writes run one at a time. A message can therefore arrive while the app is open.
- `Capture` tells the screens to reload when it changed something in the background.

## From payment to entry

Nothing becomes an entry without an answer.

```mermaid
flowchart TD
    A["SMS or notification arrives"] --> B{"Is it switched on,<br/>and the app ticked?"}
    B -- no --> X["Ignored"]
    B -- yes --> C{"Is it a payment?"}
    C -- "no: OTP, offer, reminder, failed" --> X
    C -- yes --> D{"Known already?"}
    D -- yes --> E["Missing details are added<br/>to the known payment"]
    D -- no --> F["Stored as waiting"]
    F --> G["Notification with a suggestion"]
    F --> H["Review list on Home"]
    F --> I["Reminder at about 20:30"]
    G --> J{"Your answer"}
    H --> J
    I --> H
    J -- "Save, Type or Edit" --> K["Entry saved"]
    J -- "Not an expense" --> L["Removed from the list"]
    K --> M["Payee, category and account remembered"]
    K --> N["Message text deleted"]
    L --> N
```

Android may stop a background app, so the inbox is also checked each time the app opens, from an hour before the last check.

## How the app chooses a suggestion

```mermaid
flowchart TD
    A["Waiting payment"] --> B["Account: the one linked<br/>to these last digits"]
    B --> C{"Fund or broker, and an<br/>investment account exists?"}
    C -- "yes, unless filed as<br/>a transfer before" --> D{"Does exactly one<br/>account name match?"}
    D -- yes --> E["Suggest a transfer to it"]
    D -- no --> F["Offer the investment accounts"]
    C -- no --> G{"Do past choices<br/>for this payee agree?"}
    G -- yes --> H["Suggest that choice"]
    G -- no --> I["Offer the likely choices,<br/>none selected"]
```

Past choices come from confirmed payments and corrections. Once a day, the app also compares messages of the last
year with entries typed by hand, and learns from the pairs that match clearly.

## Same payment, two messages

```mermaid
flowchart TD
    A["New payment with the same<br/>amount as a stored one"] --> N{"Both automatic debits<br/>such as NACH or ACH?"}
    N -- yes --> P{"Same type?"}
    P -- yes --> Q["Same if the text is equal<br/>and within 10 minutes"]
    P -- no --> R["Same if within a day"]
    N -- no --> B{"Do both have a<br/>reference number?"}
    B -- yes --> C["Same if the numbers<br/>are equal"]
    B -- no --> D["Same if within 10 minutes, and<br/>the text is equal or the source differs"]
```

An entry of the same amount on the same day may have been typed by hand. The payment then says "May already be entered".

## Data

Everything is in one SQLite file, `finance.db`. Amounts are whole paise, so there are no rounding errors.

```mermaid
erDiagram
    account ||--o{ tx : "paid from"
    account |o--o{ tx : "transferred to"
    category |o--o{ tx : "filed under"
    category |o--o{ category : "parent of"
    tx ||--o{ tx_tag : "has"
    tx ||--o| tx_payee : "remembers"
    account |o--o{ account_ending : "linked to"
    account {
        int id PK
        text name
        text grp "account type"
    }
    category {
        int id PK
        int parent_id FK
        text name
        int kind "income or expense"
        int hidden
        text icon
    }
    tx {
        int id PK
        int kind "income, expense, transfer"
        int paise
        int account_id FK
        int to_account_id FK "transfers only"
        int category_id FK
        text note
        text details
        int time
    }
    tx_tag {
        int tx_id PK
        text tag PK
    }
    tx_payee {
        int tx_id PK
        text payee
        text ending
    }
    account_ending {
        text ending PK
        text bank
        int card
        int account_id FK
    }
    pending {
        int id PK
        text source "sms or app"
        int paise
        text payee
        text ending
        text ref "reference number"
        int time
        text message "emptied when answered"
        int hash
        int answered
    }
    ignored_suggestion {
        text key PK
    }
```

- `pending` holds detected payments. Answered ones stay, without the text, so that they are not offered again.
- `ignored_suggestion` holds the Tidy up suggestions you turned down.
- Balances are not stored. They are added up from the entries.
- After changing a table, raise the version in `Db.kt` and add the step to `onUpgrade`.

A backup is a copy of this file and is not encrypted. Settings such as the theme and the app lock are kept separately
and are not part of it. Import also reads Money Manager files (`.mmbak`) and replaces all data in the app.

## Privacy and permissions

| Permission | Needed for | When |
|---|---|---|
| Read and receive SMS | Finding payments in bank messages | Only after you turn it on |
| Notification access | Finding payments in the apps you tick | Only after you turn it on |
| Show notifications | Asking about a payment | With automatic entry |
| Fingerprint or face | App lock | Only after you turn it on |

- Without internet permission, the app itself cannot send data anywhere.
- Android's own cloud backup is switched off for the app.
- On a locked phone, a notification can't save anything. If the phone hides private notifications, it says only "Payment to review".
- Message texts are never written to the log.

## Releases

```mermaid
flowchart LR
    A["Feature branch"] --> B["main"]
    B --> C["scripts/release.sh<br/>tests, builds, tags"]
    C --> D["Push main and the tag"]
    D --> E["GitHub Actions<br/>tests, builds, signs"]
    E --> F["GitHub release<br/>with APK and changes"]
```

See [Versions](../README.md#versions) for the steps.

## Where to find things

All code is in `app/src/main/java/io/github/camitr/myfinance/`.

| File | What it does |
|---|---|
| `MainActivity.kt`, `MainViewModel.kt` | Start of the app, permissions, state of the screens |
| `Screens.kt`, `Home.kt`, `Transactions.kt`, `Stats.kt`, `Accounts.kt` | Navigation and the main screens |
| `Editor.kt`, `CategoryIcons.kt` | Form for an entry, category icons |
| `Detect.kt` | Reads a payment from a text. New bank formats go here |
| `Capture.kt` | SMS, notifications and the evening reminder |
| `Review.kt` | Payments to review, and the Automatic entry settings |
| `Tidy.kt` | Suggestions for categories and accounts |
| `Model.kt` | Data classes, suggestions, totals and search |
| `Db.kt`, `Importer.kt`, `Sample.kt` | Database, import of backups, what a new install starts with |
| `Settings.kt`, `Theme.kt`, `Lock.kt`, `Widget.kt` | Settings, colours, app lock, widget |

Tests are in `app/src/test/`. They run on the computer, without a phone: `./gradlew testDebugUnitTest`.
They use invented names and numbers. Never add real messages or account data.
