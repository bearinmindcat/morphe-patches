package org.ungoogled.patches.gmail

import app.morphe.patcher.StringComparisonType
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import org.ungoogled.patches.gmail.GmailConstants.COMPATIBILITY_GMAIL
import org.ungoogled.patches.gmail.GmailConstants.GMAIL_EXTENSION

/**
 * The message view's own JS (assets/script.js) restores a blocked image's real src through this function. Its
 * own name and the inner helper that makes the element visible again are both just minifier-assigned one-letter
 * names that move between builds (2026.11.02: function Za(...){...d||(U(a,c),...)}; 2026.12.07: Ya(...)/W(...)) --
 * matched as holes in an otherwise pinned literal, not hardcoded.
 */
private val UNBLOCK_FUNCTION_REGEX = Regex(
    """function ([A-Za-z_$][A-Za-z0-9_$]*)\(a,b\)\{var c=a\.getAttribute\("blocked-src"\);if\(c\)\{var d=!1;""" +
        """if\(c\.indexOf\("https://mail\.google\.com"\)==0\|\|c\.indexOf\("https://"\+IMAP_INLINE_ATTACHMENT_AUTHORITY\)==0\)""" +
        """d=ConversationView\.downloadInlineAttachment\(JS_TOKEN,c,b\);""" +
        """d\|\|\(([A-Za-z_$][A-Za-z0-9_$]*)\(a,c\),a\.removeAttribute\("blocked-src"\),ha\(a\)\)\}\}""",
)

/** A tracking-pixel check, inserted right before that restore; skips elements too small or hidden to be a real picture. */
private const val PIXEL_CHECK = """
function ungoogledIsTrackingPixel(a){try{
var s=(a.getAttribute?a.getAttribute("style"):null)||"";
if(/(?:^|[;\s])display\s*:\s*none/i.test(s))return!0;
if(/(?:^|[;\s])visibility\s*:\s*hidden/i.test(s))return!0;
var om=s.match(/(?:^|[;\s])opacity\s*:\s*([0-9.]+)/i);
if(om&&parseFloat(om[1])===0)return!0;
var wm=s.match(/(?:^|[;\s])width\s*:\s*([0-9.]+)px/i),hm=s.match(/(?:^|[;\s])height\s*:\s*([0-9.]+)px/i);
var wa=a.getAttribute?a.getAttribute("width"):null,ya=a.getAttribute?a.getAttribute("height"):null;
var w=wm?parseFloat(wm[1]):(wa!=null?parseFloat(wa):NaN),h=hm?parseFloat(hm[1]):(ya!=null?parseFloat(ya):NaN);
if(!isNaN(w)&&!isNaN(h)&&w<=2&&h<=2)return!0;
return!1
}catch(e){return!1}}
"""

private val gmailBlockTrackingPixelsScriptPatch = resourcePatch(
    description = "Adds a tiny-or-hidden-image check to the message view's own image-restoring script.",
) {
    execute {
        val path = "assets/script.js"
        val file = get(path)
        if (!file.exists()) throw PatchException("$path not found")
        val script = file.readText()
        val matches = UNBLOCK_FUNCTION_REGEX.findAll(script).toList()
        val match = matches.singleOrNull()
            ?: throw PatchException("$path's image-restoring function has changed (matched ${matches.size})")
        val showFunction = match.groupValues[2]
        val unblockCall = """d||($showFunction(a,c),a.removeAttribute("blocked-src"),ha(a))"""
        if (script.indexOf(unblockCall) < 0 || script.indexOf(unblockCall) != script.lastIndexOf(unblockCall)) {
            throw PatchException("$path's image restore is no longer the one expected call")
        }
        val unblockCallReplacement =
            """d||(ungoogledIsTrackingPixel(a)?a.removeAttribute("blocked-src"):($showFunction(a,c),a.removeAttribute("blocked-src"),ha(a)))"""
        file.writeText(PIXEL_CHECK.replace("\n", "") + script.replace(unblockCall, unblockCallReplacement))
    }
}

/** The message view's own WebViewClient, the one whose logger carries this exact name. */
private const val CONVERSATION_WEB_VIEW_CLIENT = "ConversationWebViewClient"

@Suppress("unused")
val gmailBlockTrackingPixelsPatch = bytecodePatch(
    name = "Block tracking pixels",
    description = "Drops tiny or hidden images and known tracker hosts once pictures are shown, not normal images.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_GMAIL)
    extendWith(GMAIL_EXTENSION)
    dependsOn(gmailBlockTrackingPixelsScriptPatch)

    execute {
        val candidates = classDefByStrings(CONVERSATION_WEB_VIEW_CLIENT, StringComparisonType.EQUALS)
            .filter { !it.type.startsWith("Lorg/ungoogled/") }
        val client = candidates.singleOrNull {
            it.methods.any { m ->
                m.name == "shouldInterceptRequest" &&
                    m.parameterTypes.map(CharSequence::toString) == listOf("Landroid/webkit/WebView;", "Landroid/webkit/WebResourceRequest;")
            }
        } ?: throw PatchException(
            "expected one class logging as \"$CONVERSATION_WEB_VIEW_CLIENT\" with shouldInterceptRequest(WebView, WebResourceRequest), found " +
                candidates.size,
        )
        val method = mutableClassDefBy(client.type).methods.single {
            it.name == "shouldInterceptRequest" &&
                it.parameterTypes.map(CharSequence::toString) == listOf("Landroid/webkit/WebView;", "Landroid/webkit/WebResourceRequest;")
        }
        // p2 is the request; a blocked host returns immediately. /range: whatever register count this build gives
        // the method, p2 may sit past v15. v0 is always safe here -- the method's own first instruction has to
        // write it before reading it, wherever that lands, so whatever we leave in it is overwritten right after.
        method.addInstructions(
            0,
            """
                invoke-static/range { p2 .. p2 }, Lorg/ungoogled/gmail/TrackingPixels;->blocked(Landroid/webkit/WebResourceRequest;)Landroid/webkit/WebResourceResponse;
                move-result-object v0
                if-eqz v0, :ungoogled_tracking_pixel_pass
                return-object v0
                :ungoogled_tracking_pixel_pass
            """,
        )
    }
}
