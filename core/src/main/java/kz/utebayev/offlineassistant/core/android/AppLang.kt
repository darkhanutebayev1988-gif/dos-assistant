package kz.utebayev.offlineassistant.core.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

/**
 * v19: one UI language for the whole app = the language chosen in Dos settings (voiceLang, default Kazakh),
 * NOT the phone's system language. "kk" has no values-kk folder, so it resolves to the default values/ (Kazakh).
 *
 * v20: [wrapUi] is for Compose. v19 put the localized createConfigurationContext() straight into LocalContext; that
 * context is not a ContextWrapper around the Activity, so rememberLauncherForActivityResult could not find the
 * ActivityResultRegistryOwner and the app crashed on start. [UiContext] IS a ContextWrapper whose base is the Activity,
 * so every lookup that walks the ContextWrapper chain (ActivityResultRegistryOwner, LifecycleOwner,
 * OnBackPressedDispatcherOwner, findActivity) still reaches MainActivity, while getResources() is localized.
 */
object AppLang {
    fun current(ctx: Context): String = runCatching { CoreSettings(ctx).voiceLang }.getOrDefault("kk").ifBlank { "kk" }

    /** Localized context for non-UI strings (notifications, services). Never pass this to Compose's LocalContext. */
    fun context(ctx: Context, lang: String = current(ctx)): Context {
        val cfg = Configuration(ctx.resources.configuration)
        cfg.setLocale(Locale(lang))
        return ctx.createConfigurationContext(cfg)
    }

    /** Compose UI context: keeps [base] (the Activity) in the wrapper chain, shows strings in [lang]. */
    fun wrapUi(base: Context, lang: String): Context = UiContext(base, context(base, lang))

    class UiContext(base: Context, private val localized: Context) : ContextWrapper(base) {
        override fun getResources(): Resources = localized.resources
        override fun getAssets(): AssetManager = localized.assets
    }

    /** The Activity behind a context, following ContextWrapper links (null if there is none). */
    fun findActivity(ctx: Context?): Activity? {
        var c = ctx
        var guard = 0
        while (c != null && guard++ < 20) {
            if (c is Activity) return c
            c = (c as? ContextWrapper)?.baseContext
        }
        return null
    }
}
