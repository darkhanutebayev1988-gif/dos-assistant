package kz.utebayev.offlineassistant.core.messages

import android.content.Context
import kz.utebayev.offlineassistant.core.stage4.GrantKind
import kz.utebayev.offlineassistant.core.stage4.StandingGrant
import kz.utebayev.offlineassistant.core.stage4.StandingGrants

/** Persists active standing grants (contact names only, no message content). */
class GrantStore(ctx: Context) {
    private val p = ctx.applicationContext.getSharedPreferences("standing_grants", Context.MODE_PRIVATE)

    fun load(): StandingGrants = StandingGrants(p.getStringSet("g", emptySet()).orEmpty().mapNotNull { decode(it) })

    fun save(g: StandingGrants) {
        p.edit().putStringSet("g", g.all.filter { !it.revoked }.map { encode(it) }.toSet()).apply()
    }

    private fun encode(g: StandingGrant) = listOf(g.kind.name, g.grantedAtMs.toString(), (g.expiresAtMs ?: -1).toString(), g.subject).joinToString("|")
    private fun decode(s: String): StandingGrant? = runCatching {
        val parts = s.split("|", limit = 4)
        StandingGrant(GrantKind.valueOf(parts[0]), parts[3], parts[1].toLong(), parts[2].toLong().takeIf { it >= 0 })
    }.getOrNull()
}
