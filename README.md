# app980

Android app that controls a Roomba directly over the local network. No iRobot
cloud, account or server needed. The protocol is based on
[dorita980](https://github.com/koalazak/dorita980). For a browser UI, see
[web980](https://github.com/nezhar/web980).

## Features

- Find robots on the Wi-Fi and pair with BLID and password
- Status, battery, bin and errors
- Clean, pause, resume, dock, stop and find
- Save rooms from the last clean and start them again

Developed for the Roomba i7. Other models that dorita980 supports may work.

## Good to know

- The robot accepts one local connection. app980 connects only while it is open.
  Stop rest980 or web980 if it can't connect.
- Some firmware doesn't hand out its password locally. Use the credentials from
  your rest980 setup, or dorita980's `get-roomba-password-cloud`.
- The robot's self-signed certificate is pinned when pairing. The password is
  encrypted with the Android Keystore.

## Development

Requires JDK 17+ and the Android SDK.

```sh
./gradlew :robot:test :app:assembleDebug
```

`robot/` holds the protocol without Android dependencies, `app/` the UI.

To work without a robot, run `node tools/fake-robot.mjs` and pair the emulator
with `10.0.2.2`, BLID `fake`, password `secret`.

## License

[MIT](LICENSE)
