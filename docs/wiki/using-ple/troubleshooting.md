# Troubleshooting

Start here: **Logs** shows each request a tweak answered. No entries for your app means its traffic does not
reach PLE.

| Problem | Try |
|---|---|
| App shows "no connection" | Is the tweak on? Open **System**: the features your mode needs should say *Active*. Tap **Repair**. |
| Certificate error on Android 2.3 | Restart the phone after setup. Android 2.3 loads certificates only at boot. |
| VPN mode: nothing happens | **System → VPN** must be *Running*. Another VPN app can take over: turn it off. |
| "Update required" screen | Clear the app's data (**Settings → Apps → the app → Clear data**) with the tweak on. Check the tweak's root features. |
| Tweak list is empty | **Browse → Refresh**. Check the phone's date: a wrong date breaks HTTPS. |
| Signature *UNKNOWN* | You do not trust that key. Add its `.pub` in **Settings**, or ask its author. |
| Phone is slow after many tweaks | Turn off the ones you do not use. Each on/off takes about a second. |

## Report a bug

1. **Logs → Export** (or **Share log**).
2. Check the log for personal data. PLE masks tokens, passwords, phone numbers and locations, but check anyway.
3. Open an issue on GitHub with: phone model, Android version, app version, tweak version, log.
