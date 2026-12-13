# Write tweaks with an AI agent

An AI coding agent such as **Claude Code** or **OpenAI Codex** can read the old app's code, find its requests and
write the tweak for you. You stay in charge: you provide the APK and the phone, you test, and you decide what
gets published.

## What you need

| | Why |
|---|---|
| A computer set up for tweaks | [Windows](../writing-tweaks/setup-windows.md) · [macOS](../writing-tweaks/setup-macos.md) · [Linux](../writing-tweaks/setup-linux.md): JDK, Android SDK, `ple`, apktool |
| The agent | Claude Code (<https://claude.com/claude-code>) or Codex CLI (<https://github.com/openai/codex>) |
| The old app's APK | from your own phone: see [Study the old app](../writing-tweaks/study-the-app.md#1-get-the-apk-from-your-own-phone) |
| The phone | with PLE, USB debugging on, `adb devices` shows it |
| Your signing key | `ple keygen ~/.ple/keys/me` (once) |
| What you know | app version, what used to work, what you see now, a data source idea if you have one |

## Steps

1. Make a work folder and put the APK in it:

   ```sh
   mkdir ~/tweaks/oldweather && cd ~/tweaks/oldweather
   cp ~/Downloads/oldweather-1.4.apk .
   ```

2. Start the agent in that folder: `claude` (Claude Code) or `codex` (Codex).
3. Open [the ready prompt](prompt.md), fill in the **YOUR DETAILS** block, and paste the whole prompt.
4. The agent unpacks the APK, lists the hosts and requests it found, and asks you about anything unclear.
5. It writes the tweak, builds it and installs it on the phone. You open the old app and say what you see.
6. Repeat step 5 until the app works. Send the agent the **Logs** text or `adb logcat -s PLe` output when
   something fails.
7. Publish it yourself: [Publish](../writing-tweaks/publish.md).

## Good to know

- **Read before you allow.** The agent asks before it runs commands. Read them. It should never upload the APK,
  print your `.key` file, or send your data anywhere.
- **Test every change on the phone.** An agent's code can look right and still fail on Android 2.3.
- **One app per session.** Start a fresh session for another app. Long sessions get confused.
- **Small steps.** Ask for one screen of the app at a time: "make the home feed work", then "make search work".
- **Logins and paid services:** the agent must not bypass logins, paywalls or anti-bot protection. If an app
  needs that, find another data source.
