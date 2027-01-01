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

Needs Android 8.0 or later.

1. On your phone, open the [latest release](https://github.com/camitr/my-finance/releases/latest)
   and download the `my-finance-X.Y.Z.apk` file under **Assets**.
2. Open the downloaded file. If Android asks, allow your browser or file manager to
   **install unknown apps**, then go back and open the file again.
3. Tap **Install**. Android may warn you because the app is not from the Play Store.
4. Open **My Finance** and tap **+** to add your first entry. Common accounts and categories
   are already there, and you can change them under **Accounts** and **Settings**.

### Automatic entry (optional)

It is off until you turn it on under **Settings > Automatic entry**.

- **Read bank SMS** looks for payments in messages from Indian banks. It needs the SMS permission.
- **Read app notifications** looks at the apps you tick, and no others. It needs notification access.
- Each payment waits for your answer: save it as suggested, edit it, or mark it as not an expense.
  The app learns from your earlier entries, your choices and your corrections. It suggests a category
  when past choices for a payee agree, and otherwise offers the likely ones.
- In the notification you can also type what it was for, such as "milk", and the app finds the category.
  The note of any new entry does the same. The text typed in Google Pay is not in the bank's SMS, so it can't be read.
- Payments still waiting are mentioned in a reminder at about 8:30 in the evening.
- Messages are read on the phone only. The text is kept until you answer, then deleted. A backup
  made before that contains it.

Banks may send no SMS for payments of ₹500 or less. Email alerts can fill the gap: register your email
with the bank, let Gmail notify you of its messages, and tick Gmail under **Apps to read**.

Android is careful with apps from outside the Play Store that ask for these permissions. If a switch
is greyed out, open the phone's settings for My Finance, tap the three dots and choose
**Allow restricted settings**. Play Protect may also warn about the app or block the installation.

**To update**, install the newer APK over the old one. Your data is kept.

**Back up your data** now and then with **Settings > Export backup**. Uninstalling the app deletes
its data, and the backup file is not encrypted, so keep it somewhere private.

# Development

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
