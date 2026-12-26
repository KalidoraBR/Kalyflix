package com.nuvio.tv.core.server

import android.content.Context
import android.text.TextUtils
import com.nuvio.tv.R
import fi.iki.elonen.NanoHTTPD
import java.security.SecureRandom

/**
 * KALYFLIX: a pagina em que a pessoa cadastra a lista de IPTV pelo celular. So existe enquanto o QR code
 * esta na tela, so responde a quem leu o QR code (chave no endereco) e nunca mostra o que ja foi salvo.
 */
class LivePlaylistConfigServer private constructor(
    port: Int,
    private val context: Context,
    /** null = salvou; senao, o texto do erro. */
    private val onSubmit: (Map<String, String>) -> String?
) : NanoHTTPD(port) {
    val key: String = ByteArray(9).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }

    override fun serve(session: IHTTPSession): Response {
        if (session.uri != "/$key") return newFixedLengthResponse(Response.Status.NOT_FOUND, MIME_PLAINTEXT, "404")
        if (session.method == Method.GET) return page(form(emptyMap(), null))
        val length = session.headers["content-length"]?.toLongOrNull() ?: 0L
        if (session.method != Method.POST || length !in 1..MAX_BODY) {
            return newFixedLengthResponse(Response.Status.BAD_REQUEST, MIME_PLAINTEXT, "400")
        }
        session.parseBody(HashMap())
        val values = FIELDS.associateWith { session.parameters[it]?.firstOrNull().orEmpty() }
        val error = onSubmit(values)
        return page(if (error == null) "<h1>${text(R.string.live_list_phone_done)}</h1>" else form(values, error))
    }

    private fun text(id: Int) = TextUtils.htmlEncode(context.getString(id))

    private fun page(body: String): Response = newFixedLengthResponse(
        Response.Status.OK, "text/html; charset=utf-8",
        """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><title>Kalyflix</title><style>
body{background:#0b0b0b;color:#fff;font:17px sans-serif;max-width:480px;margin:auto;padding:24px}h1{font-size:22px}
label{display:block;margin:16px 0 6px;color:#bbb}input,select,button{width:100%;box-sizing:border-box;font-size:17px;padding:13px;border:0;border-radius:6px;background:#242424;color:#fff}
button{margin-top:24px;background:#fff;color:#000;font-weight:bold}.e{background:#5b1c1f;padding:12px;border-radius:6px}</style></head><body>$body</body></html>"""
    ).apply { addHeader("Cache-Control", "no-store") }

    private fun form(values: Map<String, String>, error: String?): String {
        val xtream = values["kind"] == "xtream"
        fun input(name: String, label: Int, extra: String = "") =
            "<label>${text(label)}</label><input name=\"$name\" autocapitalize=\"off\" autocorrect=\"off\" autocomplete=\"off\" $extra value=\"${TextUtils.htmlEncode(values[name].orEmpty())}\">"
        return "<h1>${text(R.string.live_list_title)}</h1>" +
            (error?.let { "<p class=\"e\">${TextUtils.htmlEncode(it)}</p>" } ?: "") +
            "<form method=\"post\" onsubmit=\"b.disabled=true;b.textContent='${text(R.string.live_list_checking)}'\">" +
            "<label>${text(R.string.live_list_phone_kind)}</label><select name=\"kind\" onchange=\"x.hidden=this.value!='xtream'\">" +
            "<option value=\"m3u\">${text(R.string.live_list_kind_m3u)}</option>" +
            "<option value=\"xtream\"${if (xtream) " selected" else ""}>${text(R.string.live_list_kind_xtream)}</option></select>" +
            input("name", R.string.live_list_field_name) + input("url", R.string.live_list_field_address, "inputmode=\"url\" required") +
            "<div id=\"x\"${if (xtream) "" else " hidden"}>" + input("user", R.string.live_list_field_user) +
            input("password", R.string.live_list_field_password) + "</div>" +
            "<button id=\"b\">${text(R.string.action_save)}</button></form>"
    }

    companion object {
        private val FIELDS = listOf("kind", "name", "url", "user", "password")
        private const val MAX_BODY = 16_384L

        fun start(context: Context, onSubmit: (Map<String, String>) -> String?): LivePlaylistConfigServer? {
            for (port in 8110 until 8120) {
                val server = LivePlaylistConfigServer(port, context, onSubmit)
                if (runCatching { server.start(SOCKET_READ_TIMEOUT, false) }.isSuccess) return server
            }
            return null
        }
    }
}
