package io.github.panizzutti.pitstop.adr

import io.github.panizzutti.pitstop.i18n.Language
import java.io.BufferedReader
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class Article(val title: String, val language: Language, val related: Boolean) {
    val snapshotPath
        get() = "adr/wiki/" + language.code + ".tsv"

    /** Open just the selected lead, without loading a language's text into memory on startup. */
    fun introduction(reader: BufferedReader): Introduction? {
        val key = title + "\t"
        val row = reader.lineSequence().firstOrNull { it.startsWith(key) } ?: return null
        val data = row.split('\t', limit = 4)
        if (data.size != 4) return null
        val id = data[1].toLongOrNull()?.takeIf { it > 0 } ?: return null
        val revision = data[2].toLongOrNull()?.takeIf { it > 0 } ?: return null
        val body = data[3].takeIf { it.isNotBlank() } ?: return null
        return Introduction(this, id, revision, body.replace("\\n", "\n\n"))
    }

    val url: String
        get() {
            val path =
                URLEncoder.encode(title.replace(' ', '_'), StandardCharsets.UTF_8.name())
                    .replace("+", "%20")
            return "https://" + language.code + ".wikipedia.org/wiki/" + path
        }
}

data class Introduction(
    val article: Article,
    val pageId: Long,
    val revision: Long,
    val body: String,
) {
    val source
        get() = "https://" + article.language.code + ".wikipedia.org/w/index.php?oldid=" + revision

    companion object {
        const val LICENSE = "https://creativecommons.org/licenses/by-sa/4.0/"
    }
}

data class Photograph(
    val key: String,
    val title: String,
    val author: String,
    val license: String,
    val legalUrl: String,
    val originalUrl: String,
) {
    val path
        get() = "adr/photos/$key.webp"

    init {
        require(key.matches(Regex("[a-z0-9_]{1,60}")))
        require(title.isNotBlank() && author.isNotBlank() && license.isNotBlank())
        require(URI(legalUrl).let { it.scheme == "https" && it.host == "creativecommons.org" })
        require(
            URI(originalUrl).let {
                it.scheme == "https" &&
                    it.host == "commons.wikimedia.org" &&
                    it.path.startsWith("/wiki/File:")
            }
        )
    }
}

/**
 * Optional reading. The plate match and all safety information are independent of these extracts.
 */
data class Reading(
    val topic: Terms,
    val family: Terms,
    val related: Boolean,
    val photo: Photograph?,
    val broader: Set<String> = emptySet(),
) {
    fun articles(language: Language): List<Article> {
        val translated = topic(language).takeUnless { it == "-" }
        if (translated != null)
            return listOf(Article(translated, language, related || language.code in broader))
        return listOfNotNull(
            family(language).takeUnless { it == "-" }?.let { Article(it, language, true) },
            Article(topic.en, Language.EN, related),
        )
    }

    companion object {
        fun read(
            titles: BufferedReader,
            photos: BufferedReader,
            links: BufferedReader,
        ): Map<String, Reading> {
            val subjects =
                titles
                    .lineSequence()
                    .map {
                        val words = it.split('\t')
                        require(words.size == 2 && words[0] != "-" && words.none(String::isBlank))
                        Terms(words[0], words[1])
                    }
                    .toList()
            val pictures =
                photos.lineSequence().associate {
                    val parts = it.split('\t')
                    require(parts.size == 6)
                    parts[0] to
                        Photograph(parts[0], parts[1], parts[2], parts[3], parts[4], parts[5])
                }
            return links
                .lineSequence()
                .associate {
                    val cols = it.split('\t')
                    require(cols.size == 6 && Plate.isUn(cols[0]) && cols[3] in listOf("0", "1"))
                    val example = if (cols[4] == "-") null else pictures.getValue(cols[4])
                    require(cols[5] == "-" || cols[5] == Language.IT.code)
                    cols[0] to
                        Reading(
                            subjects[cols[1].toInt()],
                            subjects[cols[2].toInt()],
                            cols[3] == "1",
                            example,
                            if (cols[5] == "-") emptySet() else setOf(cols[5]),
                        )
                }
                .also { require(it.size == Catalog.COUNT) }
        }
    }
}
