# my-finance

## Test on a phone over Wi-Fi

Needs Android 11 or later, with the phone and computer on the same Wi-Fi.

1. On the phone, open Settings > About phone and tap **Build number** 7 times.
2. In Developer options, turn on **Wireless debugging**.
3. Once per computer, run `scripts/dev-phone.sh pair` and enter the address and code
   from **Pair device with pairing code** (its port differs from the main screen's).
4. Run `scripts/dev-phone.sh`. Each saved change is built, installed and opened on the
   phone. App data is kept. If the phone is not found, run
   `scripts/dev-phone.sh watch IP:port` with the address on the main Wireless debugging screen.
