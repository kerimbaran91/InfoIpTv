package com.kerim.infoiptv.data

import java.text.Normalizer

object Titles {
    private val prefix = Regex("^\\s*(?:[|\\[(]\\s*[A-Za-z0-9+]{1,6}\\s*[|\\])]\\s*|[A-Z]{2,4}\\s*[-|]\\s+)+")
    private val tags = Regex("\\b(4K|UHD|FHD|HD|SD|HEVC|H\\.?265|1080p|720p|2160p|MULTI|MULTISUB|DUAL|SUB|OMU|DE|GER|GERMAN|DEU|EN|ENG|TR)\\b", RegexOption.IGNORE_CASE)
    private val brackets = Regex("[\\[(][^\\])]*[\\])]")
    private val year = Regex("\\b(19|20)\\d\\d\\b")

    /**
     * Title as people would type it: "|DE| Avatar: The Way of Water (2022) 4K" → "Avatar: The Way of Water".
     * Shown on screen and typed into the TiviMate search.
     */
    /** Decorations like ᴴᴰ ⁴ᴷ ʀᴀᴡ ★ ➾ that some providers put into titles */
    private val fancy = Regex("[\\u02B0-\\u02FF\\u1D00-\\u1DBF\\u2070-\\u209F\\u2190-\\u2BFF\\u2580-\\u27BF\\uFE00-\\uFE0F]|[\\uD83C-\\uDBFF][\\uDC00-\\uDFFF]")
    private val junk = Regex("[^\\p{L}\\p{N} :'&.,!?\\-]")

    fun display(raw: String): String {
        var s = raw.replace(fancy, " ").replace(junk, " ")
        s = s.replace(prefix, "")
        s = s.replace(brackets, " ")
        s = s.replace(tags, " ")
        s = s.replace(Regex("\\s+-\\s*$"), "")
        // a trailing release year goes ("Dune 2021"), a year that is part of the title stays ("Blade Runner 2049")
        Regex("\\s[-–]?\\s*((?:19|20)\\d\\d)\\s*$").find(s)?.let { m ->
            if (m.groupValues[1].toInt() <= 2030) s = s.substring(0, m.range.first)
        }
        s = s.replace(Regex("\\s{2,}"), " ").trim().trim('-', '|', ' ', ':')
        return s.ifBlank { raw.trim() }
    }

    /** For the YouTube search: title only – no years, no ratings like "5.2" */
    fun searchTitle(raw: String): String =
        (if (isEpisode(raw)) show(raw) else display(raw)).replace(Regex("\\b(19|20)\\d\\d\\b")) { m -> if (m.value.toInt() <= 2030) " " else m.value }.replace(Regex("\\b\\d+[.,]\\d+\\b"), " ")
            .replace(Regex("\\s{2,}"), " ").trim().trim('-', ':', ' ').ifBlank { display(raw) }

    private val epRx = Regex("(\\d+\\s*\\.?\\s*B[öo]l[üu]m|\\bS\\d{1,2}\\s*E\\d{1,3}\\b|\\bFolge\\s*\\d+|\\bEpisode\\s*\\d+|\\b\\d+\\s*\\.?\\s*Sezon)", RegexOption.IGNORE_CASE)

    private val release = Regex("\\b(AMZN|NF|NETFLIX|DSNP|DISNEY|HMAX|ATVP|WEB|WEBRIP|WEB-DL|BLURAY|HDR|DV|IMAX|EXTENDED|UNCUT)\\b", RegexOption.IGNORE_CASE)

    /** Key for finding duplicates: title without year, rating, quality and release tags */
    fun key(raw: String): String = norm(searchTitle(raw).replace(release, " "))

    fun isEpisode(raw: String) = epRx.containsMatchIn(raw)

    /** Name of the show: "Susuz Yaz 1. Bölüm 01.12.2026" → "Susuz Yaz" */
    fun show(raw: String): String {
        val d = display(raw)
        val m = epRx.find(d) ?: return d
        return d.substring(0, m.range.first).trim().trim('-', ':', ' ').ifBlank { d }
    }

    fun year(raw: String): String = year.find(raw)?.value ?: ""

    /** What goes into the search field: the main title without subtitle extras, max. 40 chars */
    fun query(raw: String): String {
        val d = if (isEpisode(raw)) show(raw) else display(raw)
        return if (d.length <= 40) d else d.substring(0, 40).substringBeforeLast(' ')
    }

    /** For comparing: lower case, no accents/punctuation */
    fun norm(s: String): String {
        val n = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return n.replace("ß", "ss").replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
