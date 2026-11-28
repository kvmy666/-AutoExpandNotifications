# Auto Expand

Opens notifications for you — in pop-ups, the shade and on the lock screen.

| Pop-up opens by itself | Groups open in the shade | The app |
|---|---|---|
| ![Expanded pop-up](screenshots/popup-expanded.jpg) | ![A group in the shade](screenshots/shade-group.jpg) | ![The app home, with one colour per area](screenshots/app-home.jpg) |

## Supported phones

| Brand | System | Status |
|---|---|---|
| OnePlus / OPPO / Realme | OxygenOS 16 | Works — tested on a real phone |
| OPPO / OnePlus / Realme | ColorOS 16 | Should work — checked against the system files |
| OnePlus / OPPO / Realme | OxygenOS 15 | Should work — checked against the system files |
| OPPO / Realme | ColorOS 15, realme UI 6, ColorOS 17 base | Partly — some extras off |
| Xiaomi / Redmi / POCO | HyperOS 2, 3, 4 | Should work — checked against the system files |
| Samsung | One UI 7 | Partly — some extras off |
| Samsung | One UI 8.5 | Should work — checked against the system files |
| Google | Pixel 15, 16 | Partly — some extras off |
| Motorola / Sony / Fairphone | Android 15, 16 | Partly — some extras off |
| vivo / iQOO | Funtouch 15 | Partly — some extras off |
| Honor | MagicOS 9, 10 | Partly — some extras off |
| Meizu | Flyme 12 | Partly — some extras off |
| Nothing | Nothing OS 3, 4 | Partly — some extras off |
| ASUS | ROG UI 15, 16 | Partly — some extras off |
| nubia | RedMagicOS 10 | Partly — some extras off |
| Lenovo | ZUI 15 | Should work — checked against the system files |
| Others | Android 15, 16, 17 | Not checked yet |

Works = tested on a real phone. Should work = checked against that company’s system files. Partly = the main feature works, but some extras stay off. Not checked yet = no system files to check.

## Install

1. Install LSPosed and turn on Auto Expand.
2. Add System UI to the module’s scope.
3. Restart the phone.

## License

GPL-3.0 — see [LICENSE](LICENSE).

## Disclaimer

This app changes how your phone shows notifications. It is tested, but use it at your own risk — keep a backup and have bootloop protection ready.

## For developers

Architecture, hooks and test notes: [docs/notifications](docs/notifications/).
