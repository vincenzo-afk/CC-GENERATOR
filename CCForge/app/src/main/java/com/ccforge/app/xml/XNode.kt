package com.ccforge.app.xml

/** Minimal mutable XML element tree. Unknown content survives import → export untouched. */
class XNode(
    val name: String,
    val attrs: LinkedHashMap<String, String> = LinkedHashMap(),
    val children: MutableList<XNode> = mutableListOf(),
    var text: String? = null,
) {
    fun child(name: String) = children.firstOrNull { it.name == name }
    fun all(name: String) = children.filter { it.name == name }
    fun descendants(): Sequence<XNode> = sequence {
        for (c in children) { yield(c); yieldAll(c.descendants()) }
    }

    fun deepCopy(): XNode = XNode(name, LinkedHashMap(attrs), children.map { it.deepCopy() }.toMutableList(), text)

    fun toXml(indent: Int = 0, sb: StringBuilder = StringBuilder()): StringBuilder {
        val pad = "  ".repeat(indent)
        sb.append(pad).append('<').append(name)
        for ((k, v) in attrs) sb.append(' ').append(k).append("=\"").append(escape(v)).append('"')
        if (children.isEmpty() && text.isNullOrEmpty()) { sb.append("/>\n"); return sb }
        sb.append('>')
        if (children.isEmpty()) { sb.append(escape(text!!)).append("</").append(name).append(">\n"); return sb }
        sb.append('\n')
        if (!text.isNullOrBlank()) sb.append(pad).append("  ").append(escape(text!!.trim())).append('\n')
        for (c in children) c.toXml(indent + 1, sb)
        sb.append(pad).append("</").append(name).append(">\n")
        return sb
    }

    fun document(): String = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" + toXml()

    companion object {
        fun escape(s: String) = buildString(s.length) {
            for (ch in s) when (ch) {
                '<' -> append("&lt;"); '>' -> append("&gt;"); '&' -> append("&amp;")
                '"' -> append("&quot;"); '\'' -> append("&apos;"); else -> append(ch)
            }
        }
    }
}

class XmlParseException(msg: String) : Exception(msg)

/**
 * Safe, self-contained XML parser (README §45). It never resolves DTDs, external entities or
 * network resources: any <!DOCTYPE> or <!ENTITY> is rejected outright. Imported XML is pure data.
 */
object XmlParser {
    fun parse(input: String): XNode {
        val p = P(input)
        p.skipProlog()
        val root = p.element()
        p.skipMisc()
        if (!p.eof()) throw XmlParseException("Content after root element at ${p.i}")
        return root
    }

    private class P(val s: String) {
        var i = 0
        fun eof() = i >= s.length
        fun starts(t: String) = s.startsWith(t, i)
        fun ws() { while (!eof() && s[i].isWhitespace()) i++ }

        fun skipProlog() {
            if (starts("﻿")) i++
            skipMisc()
        }

        fun skipMisc() {
            while (true) {
                ws()
                when {
                    starts("<?") -> { val e = s.indexOf("?>", i); if (e < 0) fail("Unclosed PI"); i = e + 2 }
                    starts("<!--") -> { val e = s.indexOf("-->", i); if (e < 0) fail("Unclosed comment"); i = e + 3 }
                    starts("<!DOCTYPE") || starts("<!ENTITY") -> fail("DTD/entity declarations are not allowed")
                    else -> return
                }
            }
        }

        fun fail(m: String): Nothing = throw XmlParseException("$m (offset $i)")

        fun name(): String {
            val st = i
            while (!eof() && (s[i].isLetterOrDigit() || s[i] in "_-.:")) i++
            if (st == i) fail("Expected name")
            return s.substring(st, i)
        }

        fun element(): XNode {
            if (!starts("<")) fail("Expected '<'")
            i++
            val node = XNode(name())
            while (true) {
                ws()
                if (eof()) fail("Unexpected end in tag")
                if (starts("/>")) { i += 2; return node }
                if (s[i] == '>') { i++; break }
                val k = name(); ws()
                if (eof() || s[i] != '=') fail("Expected '='"); i++; ws()
                val q = s[i]; if (q != '"' && q != '\'') fail("Expected quote"); i++
                val e = s.indexOf(q, i); if (e < 0) fail("Unclosed attribute")
                node.attrs[k] = decode(s.substring(i, e)); i = e + 1
            }
            val text = StringBuilder()
            while (true) {
                if (eof()) fail("Unclosed <${node.name}>")
                when {
                    starts("</") -> {
                        i += 2; val n = name(); ws()
                        if (n != node.name) fail("Mismatched </$n>, expected </${node.name}>")
                        if (eof() || s[i] != '>') fail("Expected '>'"); i++
                        node.text = text.toString().takeIf { it.isNotBlank() }
                        return node
                    }
                    starts("<!--") -> { val e = s.indexOf("-->", i); if (e < 0) fail("Unclosed comment"); i = e + 3 }
                    starts("<![CDATA[") -> { val e = s.indexOf("]]>", i); if (e < 0) fail("Unclosed CDATA"); text.append(s, i + 9, e); i = e + 3 }
                    starts("<!") -> fail("Declarations are not allowed inside elements")
                    starts("<?") -> { val e = s.indexOf("?>", i); if (e < 0) fail("Unclosed PI"); i = e + 2 }
                    s[i] == '<' -> node.children += element()
                    else -> { val e = s.indexOf('<', i).let { if (it < 0) s.length else it }; text.append(decode(s.substring(i, e))); i = e }
                }
            }
        }

        fun decode(raw: String): String {
            if ('&' !in raw) return raw
            val sb = StringBuilder()
            var j = 0
            while (j < raw.length) {
                val c = raw[j]
                if (c != '&') { sb.append(c); j++; continue }
                val e = raw.indexOf(';', j)
                if (e < 0) fail("Bad entity")
                val ent = raw.substring(j + 1, e)
                sb.append(
                    when {
                        ent == "lt" -> "<"; ent == "gt" -> ">"; ent == "amp" -> "&"
                        ent == "quot" -> "\""; ent == "apos" -> "'"
                        ent.startsWith("#x") -> String(Character.toChars(ent.substring(2).toInt(16)))
                        ent.startsWith("#") -> String(Character.toChars(ent.substring(1).toInt()))
                        else -> fail("Unknown entity &$ent; (external entities are disabled)")
                    }
                )
                j = e + 1
            }
            return sb.toString()
        }
    }
}
