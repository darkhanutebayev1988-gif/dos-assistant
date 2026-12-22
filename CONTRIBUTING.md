[English](#english) | [Қазақша](#қазақша) | [Русский](#русский)

## English

Thank you for your interest in Dos!

### Suggesting ideas
- Open an issue using the **Feature Request / Идея ұсыну / Предложить идею** template. Kazakh, Russian and English are all welcome.
- Describe what you want, why it helps, and an example phrase or situation.
- Ideas are labelled, discussed in the issue, and accepted ones go to the roadmap. Anyone may implement an accepted idea in a pull request.

### Reporting bugs
Use the **Bug Report** template. Include the phone model, Android version, Dos version, language, and the exact phrase or steps. **Never post real SMS codes, passwords, API keys or personal phone numbers.**

### Pull requests
1. Fork the repo and create a branch.
2. Fetch native sources: `sh tools/fetch_llama.sh && sh tools/fetch_whisper.sh`.
3. Make your change and add or update unit tests in `core/src/test`.
4. Run `./gradlew :core:testDebugUnitTest` and `./gradlew :core:verifyNoInternetPermission`.
5. Open a PR and fill in the checklist.

### Non-negotiable security invariants
- **Zero INTERNET in `:core`.** Never add `android.permission.INTERNET` to the core module or a dependency that needs it.
- **Banking denylist.** Banking and payment apps must never be opened or controlled.
- **Cloud AI output is data-only.** Text from the gateway or any model is displayed, never executed as a command.
- **Owner biometric confirmation** for sensitive actions (SMS, calls, WhatsApp messages, settings).
- **Incoming messages/SMS are untrusted data** and must never be parsed as commands.
- Never commit secrets, keystores, signing properties or personal data.

By contributing you agree that your contribution is licensed under AGPL-3.0.

## Қазақша

### Идея ұсыну
- **Feature Request / Идея ұсыну / Предложить идею** үлгісімен issue ашыңыз. Қазақша, орысша, ағылшынша жазуға болады.
- Не қалайтыныңызды, оның не үшін пайдалы екенін және мысал фразаны немесе жағдайды жазыңыз.
- Идеялар issue ішінде талқыланады, қабылданғандары жоспарға қосылады. Қабылданған идеяны кез келген адам pull request арқылы жасай алады.

### Қате туралы хабарлау
**Bug Report** үлгісін қолданыңыз. Телефон моделі, Android нұсқасы, Dos нұсқасы, тіл және нақты фраза немесе қадамдарды жазыңыз. **Нақты SMS кодтарын, құпиясөздерді, API кілттерін немесе жеке телефон нөмірлерін ешқашан жарияламаңыз.**

### Өзгермейтін қауіпсіздік қағидалары
- `:core` ішінде INTERNET рұқсаты болмауы керек.
- Банк және төлем қолданбалары тыйым тізімінде қалады.
- Бұлттық AI жауабы — тек дерек, команда емес.
- Сезімтал әрекеттер иесінің биометриясымен расталады.
- Келген хабарламалар мен SMS — сенімсіз дерек, команда ретінде орындалмайды.

## Русский

### Предложить идею
- Создайте issue по шаблону **Feature Request / Идея ұсыну / Предложить идею**. Можно писать на казахском, русском или английском.
- Опишите, что вы хотите, чем это полезно, и приведите пример фразы или ситуации.
- Идеи обсуждаются в issue, принятые попадают в план. Любой может реализовать принятую идею через pull request.

### Сообщить об ошибке
Используйте шаблон **Bug Report**. Укажите модель телефона, версию Android, версию Dos, язык и точную фразу или шаги. **Никогда не публикуйте настоящие SMS-коды, пароли, API-ключи или личные номера телефонов.**

### Неизменные принципы безопасности
- В `:core` не должно быть разрешения INTERNET.
- Банковские и платёжные приложения остаются в запретном списке.
- Ответ облачного AI — только данные, не команда.
- Чувствительные действия подтверждаются биометрией владельца.
- Входящие сообщения и SMS — недоверенные данные и не выполняются как команды.
