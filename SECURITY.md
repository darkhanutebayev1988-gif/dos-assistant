[English](SECURITY.md) | Қазақша және Русский — төменде / ниже

# Security Policy

## Guarantees

- **Zero-INTERNET core.** The `:core` app has no `android.permission.INTERNET`. The manifest removes it with `tools:node="remove"`, and `./gradlew :core:verifyNoInternetPermission` fails the build if any merged manifest contains it. CI runs this check on every push and pull request. Network access exists only in the separate optional `:gateway` app, which has no phone capabilities.
- **Banking denylist.** Banking and payment apps (Kaspi, Halyk/Homebank, Freedom, Jusan, Forte, BCC, Bereke Bank, Otbasy, wallets and others) are never opened or controlled by voice commands or screen control.
- **OTP redaction.** Scam-alert notifications and cards mask OTP/PIN/CVV codes and card numbers (`••••`). The audit log records sender, level and rules, not SMS text.
- **Cloud output is data.** Answers from online AI are displayed only and cannot trigger actions.
- **Biometric confirmation** is required for sensitive actions.
- **Untrusted input.** Incoming SMS and messenger messages are data, never commands.

## Reporting a vulnerability

Please **do not** open a public issue for security problems. Use GitHub's **private vulnerability reporting** on this repository (Security → Report a vulnerability). If that is unavailable, contact the maintainer through the GitHub profile @darkhanutebayev1988-gif and ask for a private channel before sharing details.

Include the Dos version, Android version, steps to reproduce, and the impact. Please do not include real personal data or codes.

---

## Қазақша

- `:core` қолданбасында `INTERNET` рұқсаты жоқ; мұны құрастыру және CI тексереді.
- Банк және төлем қолданбалары тыйым тізімінде.
- Алаяқтық ескертулерінде OTP/PIN/CVV кодтары мен карта нөмірлері `••••` болып жасырылады.
- Қауіпсіздік мәселесін **ашық issue** арқылы хабарламаңыз: GitHub-тағы жеке осалдық туралы хабарлауды (Security → Report a vulnerability) қолданыңыз.

## Русский

- У приложения `:core` нет разрешения `INTERNET`; это проверяют сборка и CI.
- Банковские и платёжные приложения находятся в запретном списке.
- В предупреждениях о мошенничестве коды OTP/PIN/CVV и номера карт маскируются (`••••`).
- Не сообщайте о проблемах безопасности в **публичных issue**: используйте приватный отчёт об уязвимости на GitHub (Security → Report a vulnerability).
