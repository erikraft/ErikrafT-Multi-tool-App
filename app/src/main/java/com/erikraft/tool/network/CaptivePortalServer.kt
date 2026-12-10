package com.erikraft.tool.network

import android.content.Context
import fi.iki.elonen.NanoHTTPD

/** Serves one of the bundled captive-portal pages from assets over plain HTTP. */
class CaptivePortalServer(
    private val context: Context,
    private val assetName: String,
    port: Int = 8080,
) : NanoHTTPD(port) {

    override fun serve(session: IHTTPSession): Response {
        val html = runCatching {
            context.assets.open("captive_portal/$assetName.html").bufferedReader().use { it.readText() }
        }.getOrElse {
            "<!doctype html><html><body><h1>Captive Portal Lab</h1><p>$assetName</p></body></html>"
        }
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", html)
    }
}