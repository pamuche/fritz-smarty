package de.smarty.fritz.data.fritz

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class Credentials(val host: String, val user: String, val password: String)

/**
 * FRITZ!Box AHA-HTTP client. Caches the SID and re-logs in transparently on 403 / invalid SID.
 */
class FritzClient(
    private val credentials: suspend () -> Credentials,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build(),
) {
    /** data.lua saves can take 10–20 s on a busy FRITZ!Box. */
    private val slowHttp by lazy { http.newBuilder().readTimeout(40, TimeUnit.SECONDS).build() }
    private val mutex = Mutex()
    private var sid: String? = null
    private var sidCreds: Credentials? = null

    private fun base(host: String): HttpUrl = "http://$host/".toHttpUrl()

    private fun get(url: HttpUrl): Pair<Int, String> {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            return r.code to (r.body?.string() ?: "")
        }
    }

    private fun tag(xml: String, name: String) =
        Regex("<$name>(.*?)</$name>", RegexOption.DOT_MATCHES_ALL).find(xml)?.groupValues?.get(1)

    private suspend fun login(c: Credentials): String = withContext(Dispatchers.IO) {
        val loginUrl = base(c.host).newBuilder().addPathSegment("login_sid.lua")
            .addQueryParameter("version", "2").build()
        val (_, first) = get(loginUrl)
        val challenge = tag(first, "Challenge") ?: throw FritzException("Keine Login-Antwort von ${c.host}")
        val blockTime = tag(first, "BlockTime")?.toIntOrNull() ?: 0
        if (blockTime > 0) throw FritzAuthException("Login für $blockTime s gesperrt (zu viele Fehlversuche)")
        val response = FritzAuth.response(challenge, c.password)
        val (_, second) = get(loginUrl.newBuilder()
            .addQueryParameter("username", c.user)
            .addQueryParameter("response", response).build())
        val newSid = tag(second, "SID")
        if (newSid == null || newSid.all { it == '0' }) throw FritzAuthException("Benutzername oder Passwort falsch")
        newSid
    }

    private suspend fun session(forceNew: Boolean = false): Pair<Credentials, String> = mutex.withLock {
        val c = credentials()
        if (forceNew || sid == null || sidCreds != c) {
            sid = login(c); sidCreds = c
        }
        c to sid!!
    }

    /** Runs an AHA switchcmd, retrying once with a fresh SID. */
    suspend fun aha(cmd: String, ain: String? = null, vararg params: Pair<String, String>): String {
        suspend fun call(force: Boolean): Pair<Int, String> {
            val (c, s) = session(force)
            val url = base(c.host).newBuilder().addPathSegments("webservices/homeautoswitch.lua")
                .addQueryParameter("switchcmd", cmd)
                .addQueryParameter("sid", s)
                .apply {
                    ain?.let { addQueryParameter("ain", it) }
                    params.forEach { (k, v) -> addQueryParameter(k, v) }
                }.build()
            return withContext(Dispatchers.IO) { get(url) }
        }
        try {
            var (code, body) = call(false)
            if (code == 403) {
                val retry = call(true); code = retry.first; body = retry.second
            }
            if (code != 200) throw FritzException("FRITZ!Box antwortet mit HTTP $code auf $cmd")
            return body
        } catch (e: IOException) {
            throw FritzException("FRITZ!Box nicht erreichbar: ${e.message}", e)
        }
    }

    suspend fun thermostats(): List<Thermostat> {
        val xml = aha("getdevicelistinfos")
        val list = AhaXmlParser.thermostats(xml)
        val groups = AhaXmlParser.groupsByMember(xml, list.associate { it.id to it.name })
        return list.map { it.copy(group = groups[it.id]) }
    }

    suspend fun setTarget(ain: String, target: Target) {
        aha("sethkrtsoll", ain, "param" to target.raw.toString())
    }

    suspend fun temperatureStats(ain: String): TemperatureStats? =
        AhaXmlParser.temperatureStats(aha("getbasicdevicestats", ain))

    suspend fun boxInfo(): BoxInfo = withContext(Dispatchers.IO) {
        val c = credentials()
        try {
            val (code, body) = get(base(c.host).newBuilder().addPathSegment("jason_boxinfo.xml").build())
            if (code != 200) throw FritzException("Box info: HTTP $code")
            AhaXmlParser.boxInfo(body)
        } catch (e: IOException) {
            throw FritzException("FRITZ!Box nicht erreichbar: ${e.message}", e)
        }
    }

    /** POST to /data.lua (web UI backend; needs the "FRITZ!Box Einstellungen" right). */
    private suspend fun dataLua(params: Map<String, String>): String {
        suspend fun call(force: Boolean): Pair<Int, String> {
            val (c, s) = session(force)
            val body = FormBody.Builder().apply {
                add("xhr", "1"); add("sid", s); add("lang", "de")
                params.forEach { (k, v) -> add(k, v) }
            }.build()
            val req = Request.Builder().url(base(c.host).newBuilder().addPathSegment("data.lua").build()).post(body).build()
            return withContext(Dispatchers.IO) {
                slowHttp.newCall(req).execute().use { r -> r.code to (r.body?.string() ?: "") }
            }
        }
        try {
            var (code, body) = call(false)
            if (code == 403) { val r = call(true); code = r.first; body = r.second }
            if (code == 403) throw FritzAuthException("Dem Benutzer fehlt die Berechtigung „FRITZ!Box Einstellungen“")
            if (code != 200) throw FritzException("FRITZ!Box antwortet mit HTTP $code")
            return body
        } catch (e: IOException) {
            throw FritzException("FRITZ!Box nicht erreichbar: ${e.message}", e)
        }
    }

    /** "Tastensperre am Heizkörperregler" – locks the buttons on the device itself. */
    suspend fun setButtonLock(deviceId: String, locked: Boolean): HkrSettings =
        writeSettings(deviceId, overrides = mapOf("locklocal" to if (locked) "on" else null),
            verify = { ("locklocal" in it.fields) == locked })

    suspend fun readSettings(deviceId: String): HkrSettings =
        HkrPageParser.parse(deviceId, dataLua(mapOf("page" to "home_auto_hkr_edit", "device" to deviceId)))

    /**
     * Saves plan and/or comfort/eco temperatures. Re-reads the page first so every other setting
     * (name, holidays, summer period, window detection …) is sent back unchanged, then verifies by reading back.
     */
    suspend fun writeSettings(
        deviceId: String,
        plan: WeekPlan? = null,
        comfort: Float? = null,
        eco: Float? = null,
        /** Extra form values; a null value removes the field (e.g. an unticked checkbox). */
        overrides: Map<String, String?> = emptyMap(),
        verify: (HkrSettings) -> Boolean = { true },
    ): HkrSettings {
        val current = readSettings(deviceId)
        val form = current.fields.filterKeys { !it.startsWith("timer_") }.toMutableMap()
        form["page"] = "home_auto_hkr_edit"
        form["apply"] = ""
        comfort?.let { form["Heiztemp"] = fmt(it) }
        eco?.let { form["Absenktemp"] = fmt(it) }
        form += (plan ?: current.plan).toFormFields()
        overrides.forEach { (k, v) -> if (v == null) form.remove(k) else form[k] = v }
        dataLua(form)
        val after = readSettings(deviceId)
        // Only compare the plan if we changed it – the box may normalise an untouched plan slightly.
        val ok = (plan == null || after.plan == plan) &&
            (comfort == null || after.comfort == comfort) && (eco == null || after.eco == eco) && verify(after)
        if (!ok) throw FritzException("FRITZ!Box hat die Änderung nicht übernommen")
        return after
    }

    private fun fmt(c: Float) = c.coerceIn(HkrSettings.OFF, HkrSettings.MAX).let {
        if (it % 1f == 0f) it.toInt().toString() else it.toString()
    }

    // --- Vorlagen ---------------------------------------------------------------------------------

    suspend fun templates(): List<FritzTemplate> {
        val list = TemplateParser.list(aha("gettemplatelistinfos"))
        val details = runCatching { TemplateParser.details(dataLua(mapOf("page" to "sh_organize"))) }.getOrDefault(emptyMap())
        return list.map { t -> details[t.id]?.let { d -> t.copy(comfort = d.comfort, eco = d.eco, plan = d.plan) } ?: t }
    }

    suspend fun applyTemplate(t: FritzTemplate) { aha("applytemplate", t.ain) }

    /** Creates a thermostat Vorlage (week plan + Komfort/Absenk) like the web UI's wizard; returns the new template. */
    suspend fun createTemplate(name: String, deviceIds: List<String>, plan: WeekPlan, comfort: Float, eco: Float): FritzTemplate {
        val before = templates().map { it.id }.toSet()
        dataLua(templateForm(name, deviceIds, plan, comfort, eco) + mapOf("page" to "sh_templ_assi", "new_or_old" to "new"))
        val created = templates().firstOrNull { it.id !in before }
            ?: throw FritzException("FRITZ!Box hat die Vorlage nicht angelegt")
        // The wizard may drop the temperatures; the edit page (as used by the web UI) stores them reliably.
        if (created.comfort == comfort && created.eco == eco) return created
        return updateTemplate(created, name, deviceIds, plan, comfort, eco)
    }

    /** Edits a Vorlage in place via the web UI's sh_templ_edit page; returns the re-read template. */
    suspend fun updateTemplate(
        t: FritzTemplate, name: String, deviceIds: List<String>, plan: WeekPlan, comfort: Float, eco: Float,
    ): FritzTemplate {
        // The box only accepts the save after the edit page was opened, like the web UI does.
        dataLua(mapOf("page" to "sh_templ_edit", "templ_id" to t.id, "selType" to "hkr", "back_to_page" to "sh_organize"))
        // Mirrors the web UI's form; holiday/summer parts are sent disabled like the UI does when unused.
        val r = dataLua(templateForm(name, deviceIds, plan, comfort, eco) + mapOf(
            "page" to "sh_templ_edit", "templ_id" to t.id, "back_to_page" to "sh_organize",
            "Holidaytemp" to fmt(eco), "HolidayEnabledCount" to "0", "SummerEnabledCount" to "0", "Roomtemp" to fmt(comfort),
        ))
        r.chunked(3000).forEach { android.util.Log.d("FritzClient", it) }
        return templates().firstOrNull { it.id == t.id } ?: throw FritzException("Vorlage nach dem Speichern nicht gefunden")
    }

    private fun templateForm(name: String, deviceIds: List<String>, plan: WeekPlan, comfort: Float, eco: Float): Map<String, String> {
        val form = linkedMapOf(
            "selType" to "hkr", "templ_name" to name, "optionHkr" to "option", "overwrite_timer" to "on",
            "Heiztemp" to fmt(comfort), "Absenktemp" to fmt(eco), "graphState" to "1", "apply" to "",
        )
        deviceIds.forEach { form["child_dev_$it"] = it }
        form += plan.toFormFields()
        return form
    }

    suspend fun deleteTemplate(t: FritzTemplate) {
        val r = dataLua(mapOf("page" to "sh_organize", "deleteTemplate" to t.id))
        if (!r.contains("\"success\":true")) throw FritzException("Vorlage konnte nicht gelöscht werden")
    }

    /** Validates credentials by forcing a fresh login. */
    suspend fun testLogin() { session(forceNew = true) }

    fun invalidate() { sid = null }
}
