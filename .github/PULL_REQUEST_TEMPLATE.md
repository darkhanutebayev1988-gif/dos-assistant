## Summary / Қысқаша / Кратко

<!-- What does this PR change and why? Link related issues: Fixes #123 -->

## Checklist

- [ ] `./gradlew :core:testDebugUnitTest` passes / өтті / проходит
- [ ] `./gradlew :core:verifyNoInternetPermission` passes, and `:core` has no `android.permission.INTERNET`
- [ ] Banking/payment apps remain blocked by the denylist
- [ ] Cloud AI output is still treated as data only, never executed
- [ ] Sensitive actions still require the owner's biometric confirmation
- [ ] Incoming SMS/messages are still treated as untrusted data
- [ ] Unit tests added or updated for the change
- [ ] No secrets, keystores, signing files or personal data included
- [ ] User-visible strings added in Kazakh, Russian and English
