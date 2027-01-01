package app.raahi.convoy

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/** The ride group this phone belongs to. Kept until the rider leaves, so going off air does not lose it. */
data class Group(
    val code: String, val leader: LeaderKey?, val leaderFp: String?,
    val meet: Meet? = null, val removed: Set<String> = emptySet(), val version: Long = 0,
) {
    val isLeader get() = leader != null
    /** What goes into an invite, so joiners know who the real leader is. */
    val inviteFp get() = leader?.fingerprint ?: leaderFp
}

class GroupStore(ctx: Context) {
    private val p = ctx.getSharedPreferences("convoy", Context.MODE_PRIVATE)
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun un(s: String) = Base64.decode(s, Base64.NO_WRAP)

    var handsFree: Boolean get() = p.getBoolean("handsFree", true); set(v) = p.edit().putBoolean("handsFree", v).apply()
    /** Off means no mobile data at all: only riders on the same Wi-Fi or hotspot. */
    var mobileData: Boolean get() = p.getBoolean("mobileData", true); set(v) = p.edit().putBoolean("mobileData", v).apply()

    var group: Group?
        get() = runCatching {
            val j = JSONObject(p.getString("group", null) ?: return null)
            val key = if (j.has("priv")) LeaderKey(un(j.getString("priv")), un(j.getString("pub"))) else null
            val meet = j.optJSONObject("meet")?.let { Meet(it.getDouble("a"), it.getDouble("o"), it.optString("l")) }
            val out = j.optJSONArray("out")
            Group(j.getString("code"), key, j.optString("fp").ifBlank { null }, meet, (0 until (out?.length() ?: 0)).map { out!!.getString(it) }.toSet(), j.optLong("v"))
        }.getOrNull()
        set(g) {
            if (g == null) { p.edit().remove("group").apply(); return }
            val j = JSONObject().put("code", g.code).put("fp", g.leaderFp ?: "").put("v", g.version).put("out", JSONArray(g.removed.toList()))
            g.leader?.let { j.put("priv", b64(it.privateDer)).put("pub", b64(it.publicDer)) }
            g.meet?.let { j.put("meet", JSONObject().put("a", it.lat).put("o", it.lon).put("l", it.label)) }
            p.edit().putString("group", j.toString()).apply()
        }

    fun create() { val k = LeaderKey.new(); group = Group(Code.new(), k, k.fingerprint) }
    fun join(i: Code.Invite) {
        val g = group
        if (g == null || g.code != i.code) group = Group(i.code, null, i.leaderFp)
    }
}
