[English](README.md) | [Қазақша](README.kk.md) | [Русский](README.ru.md)

# Dos — offline-first Android AI voice assistant

**Dos** (Kazakh for "friend") is a voice assistant for Android that does its work **on the phone**. Its core app has **no `INTERNET` permission at all**, so it cannot send your voice, messages, contacts or screen anywhere. Speech recognition, wake word, speaker verification, the optional local language model and all command logic run locally.

It understands and answers in **Kazakh, Russian and English**.

> Status: early development (v0.8.x). Built and tested mainly on Xiaomi / Android 13. Expect rough edges.

## Highlights

- **Zero-INTERNET core.** The `:core` module removes `android.permission.INTERNET` even if a library tries to add it (`tools:node="remove"`), and the `verifyNoInternetPermission` Gradle task fails the build if any merged manifest contains it. Optional online AI lives in a **separate companion app, `:gateway`**, which has only the INTERNET permission and can do nothing on the phone. The two talk over a narrow, signature-protected AIDL interface (`:ipc`).
- **Owner-only commands.** Actions run only for the owner (typed or owner voice). Text coming from a cloud AI is treated as **data only**: it is displayed, never executed.
- **Biometric confirmation.** Sending SMS, calls, WhatsApp calls/messages and other sensitive actions require fingerprint/face confirmation (BIOMETRIC_STRONG).
- **Banking app denylist.** Kaspi, Halyk/Homebank, Freedom, Jusan, Forte, BCC, Bereke Bank, Otbasy and other banking/payment apps are never opened or controlled, by voice or by screen control.
- **Anti-scam protection.** Incoming SMS are checked on the phone for Kazakh/Russian/English scam patterns. Tapping the alert opens a card with the sender, the SMS text and the reasons it was flagged. OTP/PIN/CVV codes and card numbers are masked (`••••`) in the notification and on the card.
- **Anonymization before anything leaves.** If the owner explicitly allows an online question, phone numbers, emails, IIN, cards, IBAN, addresses and names are replaced locally, and the owner sees the exact outgoing text before approving.
- **Offline speech.** Vosk and Whisper (whisper.cpp) run on the device. A wake word (optionally two words), an owner voiceprint (speaker verification), echo filtering and protection against waking on overheard conversation.
- **Background execution.** Safe commands (open/close apps, alarms, reading messages, screen navigation) run without opening Dos's window. Commands that need confirmation open the app.
- **Safe screen control.** Optional Accessibility service for "go back", "home", "scroll", "read the screen" and tapping safe buttons, never inside banking apps.
- **Everyday actions.** Alarms, reminders, opening apps by Kazakh/Russian spoken names (with case endings such as «WhatsApp-ты аш»), calls, SMS drafts, WhatsApp calls and messages to contacts, reading messenger notifications aloud, trusted contacts.
- **Tamper-evident audit log.** Append-only Room log with a SHA-256 hash chain.

## Architecture

```
┌──────────────────────────────┐        AIDL (signature permission)        ┌──────────────────────────┐
│ :core  "Dos"                 │ ───────────────────────────────────────▶ │ :gateway "Dos gateway"   │
│ NO INTERNET permission       │   sanitized prompt ──▶ text answer only   │ INTERNET only            │
│ voice, commands, policy,     │ ◀─────────────────────────────────────── │ API keys in Android      │
│ actions, scam detection      │                                           │ Keystore, no phone access│
└──────────────────────────────┘                                           └──────────────────────────┘
```

Modules:

| Module | Purpose |
|---|---|
| `core` | The offline assistant: UI, voice, intent parsing, security policy, phone actions |
| `gateway` | Optional online AI bridge (OpenAI, Gemini, Anthropic, xAI, DeepSeek); holds API keys |
| `ipc` | The narrow AIDL contract between core and gateway |

Key packages in `core`: `policy/` (intent parser, command router, action gate), `security/` (banking denylist, scam detector, OTP masking, anonymizer), `voice/` (speech engines, wake word, background runner), `android/` (phone actions, app-name matching, screen control).

## Build

Requirements: JDK 17, Android SDK (platform 34), Android NDK 27.1, CMake 3.22, Git.

```bash
git clone https://github.com/darkhanutebayev1988-gif/dos-assistant.git
cd dos-assistant
# Native sources for the offline LLM and Whisper (pinned commits):
sh tools/fetch_llama.sh
sh tools/fetch_whisper.sh
# Point Gradle to your SDK:
echo "sdk.dir=/path/to/Android/sdk" > local.properties

./gradlew :core:testDebugUnitTest
./gradlew :core:assembleDebug :gateway:assembleDebug
./gradlew :core:verifyNoInternetPermission
```

APKs: `core/build/outputs/apk/debug/` and `gateway/build/outputs/apk/debug/`.

### Signing

No signing keys are stored in this repository. Debug builds use the standard Android debug key. If you add a release signing configuration, keep keystore files and `signing.properties` outside Git (they are ignored by `.gitignore`). Core and gateway must be signed with the **same** key, because the IPC permission is signature-level.

## Privacy and security invariants

These must never be weakened (see [CONTRIBUTING.md](CONTRIBUTING.md) and [SECURITY.md](SECURITY.md)):

1. `:core` never has the `INTERNET` permission.
2. Banking and payment apps stay on the denylist.
3. Cloud AI output is data, never a command.
4. Sensitive actions need the owner's biometric confirmation.
5. Incoming messages and SMS are untrusted data and are never executed.

## Roadmap

- Better Kazakh speech recognition and wake-word accuracy
- More natural Kazakh/Russian command phrasings
- F-Droid compatible reproducible builds
- More accessibility-safe screen actions
- Community-suggested features (see below)

## Suggest an idea or contribute

Your ideas matter. Open an issue with the **Feature Request / Идея ұсыну / Предложить идею** template, in Kazakh, Russian or English. Ideas are reviewed, discussed in the issue, and accepted ones are added to the roadmap and implemented (by the maintainer or by contributors through pull requests). See [CONTRIBUTING.md](CONTRIBUTING.md).

## License

Copyright 2026 Darkhan Utebayev. Licensed under the **GNU Affero General Public License v3.0** — see [LICENSE](LICENSE).
