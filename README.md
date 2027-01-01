# My Finance

An Android app for tracking income, spending and account balances. Everything stays on your
phone: there is no account to create, no ads, and the app does not ask for internet access.

| Home | Add an expense | Daily list |
|---|---|---|
| <img src="docs/screenshots/home.png" width="240" alt="Home screen with this month's spending, top categories and the last six months"> | <img src="docs/screenshots/category.png" width="240" alt="Expense form with category icons, often used ones first"> | <img src="docs/screenshots/daily.png" width="240" alt="Entries listed by day, with an icon for each category"> |

| Charts | Accounts | Themes |
|---|---|---|
| <img src="docs/screenshots/stats.png" width="240" alt="Pie chart of spending by category"> | <img src="docs/screenshots/accounts.png" width="240" alt="Net balance and a card for each account type"> | <img src="docs/screenshots/home-violet.png" width="240" alt="Home screen in the dark Violet theme"> |

The screenshots show made-up data.

## Features

- Automatic entry: finds payments in bank SMS and app notifications, and you confirm each one
- Suggestions to tidy up categories and accounts, based on how you use them
- Income, expenses and transfers between accounts, with notes, tags and search
- Daily, calendar and monthly views
- Pie, bar and line charts, and a yearly report by category
- Your own categories, subcategories, accounts and account types
- Six colour themes, and a home-screen widget
- App lock with fingerprint, face or the phone's PIN
- Backup to a file, and import from Money Manager (`.mmbak`)

## Install on your phone

**[Download the latest version](https://github.com/camitr/my-finance/releases/latest)** (Android 8.0 or later)

<img src="docs/guide/install.svg" width="560" alt="1. Download the .apk file under Assets. 2. Allow installing from this source, only asked the first time. 3. Tap Install, then Open. 4. Tap + to add an entry.">

Android may warn you because the app is not from the Play Store.

| To | Do this |
|---|---|
| **Update** | Install the newer APK over the old one. Your data is kept. |
| **Back up** | **Settings > Export backup**. Keep the file private: it is not encrypted. |
| **Uninstall** | Export a backup first. Uninstalling deletes your data. |

## Automatic entry

Pay as usual, and My Finance suggests the entry. Nothing is added until you confirm it.

<img src="docs/guide/automatic-entry.svg" width="560" alt="A bank SMS or a notification from an app you tick is read on your phone. My Finance shows the amount, payee and suggested category. Tap Save if it is right, Type to say what it was, or Edit to change it. The entry is added and your choice is remembered.">

It is off until you turn it on:

| 1. Turn it on | 2. Review payments | 3. Change if needed |
|---|---|---|
| <img src="docs/screenshots/turn-on.png" width="240" alt="Automatic entry settings with Read bank SMS switched on"> | <img src="docs/screenshots/review.png" width="240" alt="Three payments to review, each with category choices and the buttons Not an expense, Edit and Save"> | <img src="docs/screenshots/edit.png" width="240" alt="Expense form filled in from the bank message, with categories to choose from"> |
| **Settings > Automatic entry** | **Home > payments to review** | Tap **Edit** |

Missed a notification? The payment waits in the review list, and a reminder comes at about 8:30 in the evening.

<details>
<summary><b>A switch is greyed out, or the installation is blocked</b></summary>

Android is careful with apps from outside the Play Store that read SMS or notifications.

1. Open the phone's settings for My Finance.
2. Tap the three dots and choose **Allow restricted settings**.
3. Go back to the app and turn the switch on again.

Play Protect may also warn about the app or block the installation.
</details>

<details>
<summary><b>Small payments are missing</b></summary>

Banks may send no SMS for payments of ₹500 or less. Email alerts can fill the gap:

1. Register your email address with the bank.
2. Let Gmail notify you of the bank's messages.
3. Turn on **Read app notifications** and tick Gmail under **Apps to read**.
</details>

<details>
<summary><b>The category is missing or wrong</b></summary>

The app learns from your entries, choices and corrections, so it gets better with use. For a new payee it
offers likely categories instead of picking one. Tap **Type** and enter a word such as "milk" to find the category.
Text typed in Google Pay is not in the bank's SMS, so the app can't read it.
</details>

<details>
<summary><b>What happens to my messages</b></summary>

They are read on the phone only, and the app has no internet access. Only messages from Indian banks and the
apps you tick are checked. The text of a payment is kept until you answer, then deleted. A backup made
before that contains it.
</details>

# Development

How the app is built, with diagrams: [docs/architecture.md](docs/architecture.md)

## Test on a phone over Wi-Fi

Needs Android 11 or later, with the phone and computer on the same Wi-Fi.

1. On the phone, open Settings > About phone and tap **Build number** 7 times.
2. In Developer options, turn on **Wireless debugging**.
3. Once per computer, run `scripts/dev-phone.sh pair` and enter the address and code
   from **Pair device with pairing code** (its port differs from the main screen's).
4. Run `scripts/dev-phone.sh`. Each saved change is built, installed and opened on the
   phone. App data is kept. If the phone is not found, run
   `scripts/dev-phone.sh watch IP:port` with the address on the main Wireless debugging screen.

`scripts/dev-phone.sh enable` does step 4 in the background from then on, also after a restart
(Linux with systemd). Changes made while the phone is away or Wireless debugging is off are installed
once it is back. `log` shows what it did and `disable` turns it off.

## Versions

The app uses [semantic versioning](https://semver.org). The version is in `version.properties`
and is shown in the app under Settings.

1. While working, add a line for each change under **Unreleased** in `CHANGELOG.md`.
2. Commit, then run `scripts/release.sh patch` (fixes), `minor` (new features) or `major`
   (breaking changes). It tests the app, builds the signed APK,
   commits the new version and tags it.
3. Publish it with the `git push` command it prints.
4. GitHub then tests and builds the tagged version and publishes the release with the signed APK
   and its changelog (`.github/workflows/release.yml`). To repeat it, open Actions > Release > Run workflow.

The APK contains no entries. A new install starts with the accounts and categories in `Sample.kt`.

### Release key

Every release must be signed with the same key, or phones refuse the update. It is read from
`~/my-finance-signing/signing.properties` (or the file named in `MY_FINANCE_SIGNING`), which has
`storeFile`, `keyAlias` and `password`. Back that folder up and never commit it.

For the automatic release, add two secrets on GitHub under Settings > Secrets and variables > Actions:
`SIGNING_KEY_BASE64` with the output of `base64 -w0 release.jks`, and `SIGNING_PROPERTIES` with the
content of `signing.properties`.

The Wi-Fi test build uses a different key, so a release APK can't be installed over it.
Export a backup, uninstall the test build, install the release, then import the backup.
