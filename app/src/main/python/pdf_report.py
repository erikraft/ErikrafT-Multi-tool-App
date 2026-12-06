"""Payload report PDF engine for the ErikrafT Multi-tool app.

Renders a well-formatted report (header, metadata block, monospaced source,
footer notice) with reportlab. Called from Kotlin through Chaquopy.

Every public function returns a JSON string so the Kotlin side only has to parse
one shape and never has to marshal Python objects. Nothing in this module
executes the script text it is given: the payload is treated as inert source.
"""

import base64
import json
import os
import re
import sys
from datetime import datetime

try:
    import reportlab
    from reportlab.lib import colors
    from reportlab.lib.enums import TA_LEFT
    from reportlab.lib.pagesizes import A4
    from reportlab.lib.styles import ParagraphStyle
    from reportlab.lib.units import mm
    from reportlab.platypus import (
        HRFlowable,
        Paragraph,
        Preformatted,
        SimpleDocTemplate,
        Spacer,
    )

    REPORTLAB_AVAILABLE = True
    REPORTLAB_VERSION = getattr(reportlab, "Version", "") or getattr(reportlab, "__version__", "")
    REPORTLAB_LOAD_ERROR = ""
except Exception as _import_exc:  # reportlab missing or partially installed
    REPORTLAB_AVAILABLE = False
    REPORTLAB_VERSION = ""
    REPORTLAB_LOAD_ERROR = str(_import_exc)

MAX_CODE_CHARS = 300_000
MAX_TITLE_CHARS = 120
MAX_AUTHOR_CHARS = 80
CODE_COLUMNS = 96

INVALID_FILENAME = re.compile(r"[^A-Za-z0-9._-]+")
CONTROL_CHARS = re.compile(r"[\x00-\x08\x0b\x0c\x0e-\x1f\x7f]")

# reportlab's built-in Type1 fonts are WinAnsi encoded. Map the typographic
# punctuation people paste from documents down to WinAnsi-safe equivalents and
# replace anything else so a stray emoji cannot abort the whole document.
_TRANSLITERATE = {
    "\u2018": "'",
    "\u2019": "'",
    "\u201c": '"',
    "\u201d": '"',
    "\u2013": "-",
    "\u2014": "-",
    "\u2026": "...",
    "\u2022": "*",
    "\u00a0": " ",
    "\u2192": "->",
    "\u2190": "<-",
}


def _now():
    return datetime.now().astimezone().strftime("%Y-%m-%d %H:%M:%S %z")


def _safe_text(value, limit=None):
    if value is None:
        return ""
    text = value if isinstance(value, str) else str(value)
    text = CONTROL_CHARS.sub("", text)
    for source, target in _TRANSLITERATE.items():
        text = text.replace(source, target)
    cleaned = []
    for character in text:
        code = ord(character)
        if code < 128 or code in (0x0a, 0x0d) or 160 <= code <= 255:
            cleaned.append(character)
        else:
            cleaned.append("?")
    result = "".join(cleaned)
    if limit is not None:
        result = result[:limit]
    return result


def _xml_escape(value):
    return (
        _safe_text(value)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    )


def _sanitize_filename(name, fallback):
    base = INVALID_FILENAME.sub("_", (name or "").strip()).strip("_")
    base = base[:64].strip("_")
    return base or fallback


def _obfuscate(text, key):
    """Reversible XOR+base64. Not encryption for secrecy - it keeps a report's
    payload from being readable at a glance while staying reproducible with the
    key printed in the same document."""
    key_bytes = key.encode("utf-8") or b"erikraft"
    raw = text.encode("utf-8")
    xored = bytes(byte ^ key_bytes[index % len(key_bytes)] for index, byte in enumerate(raw))
    return base64.b64encode(xored).decode("ascii")


def _wrap_block(text, width):
    lines = []
    for raw_line in text.split("\n"):
        expanded = raw_line.replace("\t", "    ")
        if not expanded:
            lines.append("")
            continue
        remaining = expanded
        while len(remaining) > width:
            lines.append(remaining[:width])
            remaining = remaining[width:]
        lines.append(remaining)
    return "\n".join(lines)


def engine_status():
    status = {
        "available": bool(REPORTLAB_AVAILABLE),
        "library": "reportlab",
        "version": REPORTLAB_VERSION,
        "python": sys.version.split()[0],
        "error": REPORTLAB_LOAD_ERROR,
    }
    return json.dumps(status)


def _styles():
    return {
        "title": ParagraphStyle(
            "Title",
            fontName="Helvetica-Bold",
            fontSize=17,
            leading=20,
            textColor=colors.HexColor("#00ff9c"),
            alignment=TA_LEFT,
        ),
        "subtitle": ParagraphStyle(
            "Subtitle",
            fontName="Helvetica-Bold",
            fontSize=12,
            leading=15,
            textColor=colors.HexColor("#0b0b0b"),
        ),
        "meta": ParagraphStyle(
            "Meta",
            fontName="Helvetica",
            fontSize=9,
            leading=13,
            textColor=colors.HexColor("#1a1a1a"),
        ),
        "section": ParagraphStyle(
            "Section",
            fontName="Helvetica-Bold",
            fontSize=10.5,
            leading=14,
            textColor=colors.HexColor("#0b3d2e"),
            spaceBefore=8,
            spaceAfter=4,
        ),
        "code": ParagraphStyle(
            "Code",
            fontName="Courier",
            fontSize=7.6,
            leading=9.4,
            textColor=colors.HexColor("#111111"),
        ),
    }


def _page_decorator(canvas, doc, meta):
    canvas.saveState()
    width, height = A4
    # Header band.
    canvas.setFillColor(colors.HexColor("#0b0b0b"))
    canvas.rect(0, height - 20 * mm, width, 20 * mm, stroke=0, fill=1)
    canvas.setFillColor(colors.HexColor("#00ff9c"))
    canvas.setFont("Helvetica-Bold", 13)
    canvas.drawString(18 * mm, height - 12.5 * mm, "ErikrafT Payload Report")
    canvas.setFont("Helvetica", 8)
    canvas.setFillColor(colors.HexColor("#8affd6"))
    canvas.drawRightString(width - 18 * mm, height - 12.5 * mm, "erikraft-multi-tool")
    # Neon rule under the band.
    canvas.setStrokeColor(colors.HexColor("#00ff9c"))
    canvas.setLineWidth(1.2)
    canvas.line(0, height - 20.4 * mm, width, height - 20.4 * mm)
    # Footer.
    canvas.setStrokeColor(colors.HexColor("#c8c8c8"))
    canvas.setLineWidth(0.5)
    canvas.line(18 * mm, 15 * mm, width - 18 * mm, 15 * mm)
    canvas.setFillColor(colors.HexColor("#444444"))
    canvas.setFont("Helvetica", 7)
    canvas.drawString(18 * mm, 11 * mm, meta["footer"])
    canvas.drawRightString(width - 18 * mm, 11 * mm, "Page %d" % doc.page)
    canvas.restoreState()


def _build_document(output_path, title, author, payload_type, language, code, obfuscate, key):
    styles = _styles()
    generated = _now()
    safe_title = title.strip() or "Payload source"
    footer = "Generated %s - static source text only; the app never executes it." % generated
    meta = {"footer": footer}

    doc = SimpleDocTemplate(
        output_path,
        pagesize=A4,
        leftMargin=18 * mm,
        rightMargin=18 * mm,
        topMargin=26 * mm,
        bottomMargin=20 * mm,
        title=safe_title,
        author=author or "ErikrafT Multi-tool",
        subject=payload_type or "Payload report",
        creator="ErikrafT Multi-tool",
        producer="reportlab",
    )

    story = []
    story.append(Paragraph(_xml_escape(safe_title), styles["subtitle"]))
    story.append(Spacer(1, 4))
    meta_rows = [
        ("Generated", generated),
        ("Author", author or "Not specified"),
        ("Payload type", payload_type or "Script"),
        ("Language", language or "Unknown"),
        ("Characters", str(len(code))),
    ]
    for label, value in meta_rows:
        story.append(Paragraph("<b>%s:</b> %s" % (_xml_escape(label), _xml_escape(value)), styles["meta"]))
    story.append(Spacer(1, 6))
    story.append(HRFlowable(width="100%", thickness=0.8, color=colors.HexColor("#00ff9c"), spaceAfter=6))
    story.append(Paragraph("SCRIPT SOURCE", styles["section"]))
    story.append(Preformatted(_safe_text(_wrap_block(code, CODE_COLUMNS)), styles["code"]))
    if obfuscate:
        story.append(Paragraph("OBFUSCATED PAYLOAD (XOR/base64, reversible)", styles["section"]))
        story.append(
            Paragraph(
                "Key: <b>%s</b> - this is reversible obfuscation, not encryption."
                % _xml_escape(key or "erikraft"),
                styles["meta"],
            )
        )
        story.append(Spacer(1, 3))
        encoded = _obfuscate(code, key)
        wrapped = _wrap_block("\n".join(encoded[i:i + 76] for i in range(0, len(encoded), 76)), 76)
        story.append(Preformatted(_safe_text(wrapped), styles["code"]))

    def decorate(canvas, document):
        _page_decorator(canvas, document, meta)

    doc.build(story, onFirstPage=decorate, onLaterPages=decorate)
    return doc.page


def _error(message):
    return json.dumps({"ok": False, "error": message})


def generate_pdf(script_content, title="", author="", payload_type="", language="",
                 output_path="", obfuscate=False, key=""):
    if not REPORTLAB_AVAILABLE:
        return _error("reportlab is not available: %s" % REPORTLAB_LOAD_ERROR)
    if script_content is None or not str(script_content).strip():
        return _error("Script content cannot be empty.")
    code = str(script_content)
    if len(code) > MAX_CODE_CHARS:
        return _error("Script exceeds the %d-character limit." % MAX_CODE_CHARS)
    if not output_path:
        return _error("No output path provided.")

    directory = os.path.dirname(output_path)
    if directory:
        os.makedirs(directory, exist_ok=True)
    if not output_path.lower().endswith(".pdf"):
        output_path += ".pdf"

    try:
        pages = _build_document(
            output_path,
            _safe_text(title, MAX_TITLE_CHARS),
            _safe_text(author, MAX_AUTHOR_CHARS),
            _safe_text(payload_type, 48),
            _safe_text(language, 32),
            code,
            bool(obfuscate),
            _safe_text(key, 64),
        )
    except Exception as exc:  # keep the failure a value, never a crash
        return _error("%s: %s" % (exc.__class__.__name__, exc))
    return json.dumps({
        "ok": True,
        "path": output_path,
        "engine": "reportlab",
        "version": REPORTLAB_VERSION,
        "pages": pages,
        "bytes": os.path.getsize(output_path),
    })


def generate_pdf_batch(items_json, output_dir):
    if not REPORTLAB_AVAILABLE:
        return _error("reportlab is not available: %s" % REPORTLAB_LOAD_ERROR)
    if not output_dir:
        return _error("No output directory provided.")
    try:
        items = json.loads(items_json) if isinstance(items_json, str) else items_json
    except Exception as exc:
        return _error("Invalid batch payload: %s" % exc)
    if not isinstance(items, list) or not items:
        return _error("Batch payload must be a non-empty list.")

    os.makedirs(output_dir, exist_ok=True)
    results = []
    used_names = set()
    for index, item in enumerate(items):
        if not isinstance(item, dict):
            results.append({"ok": False, "index": index, "error": "Entry is not an object."})
            continue
        base = _sanitize_filename(item.get("file_name") or item.get("title"), "payload_%02d" % (index + 1))
        name = base + ".pdf"
        suffix = 2
        while name.lower() in used_names:
            name = "%s_%d.pdf" % (base, suffix)
            suffix += 1
        used_names.add(name.lower())
        target = os.path.join(output_dir, name)
        result = json.loads(generate_pdf(
            item.get("code", ""),
            item.get("title", ""),
            item.get("author", ""),
            item.get("payload_type", ""),
            item.get("language", ""),
            target,
        ))
        result["index"] = index
        result["label"] = item.get("title") or name
        results.append(result)

    created = sum(1 for entry in results if entry.get("ok"))
    return json.dumps({
        "ok": created > 0,
        "count": len(results),
        "created": created,
        "failed": len(results) - created,
        "results": results,
    })
