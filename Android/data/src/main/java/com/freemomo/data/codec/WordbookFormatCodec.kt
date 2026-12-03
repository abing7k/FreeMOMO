package com.freemomo.data.codec

import com.freemomo.core.io.HashAndEncodingUtils
import com.freemomo.data.mapper.EntityMappers
import com.freemomo.domain.model.FieldMappingConfig
import com.freemomo.domain.model.VocabularyWord
import com.freemomo.domain.model.WordExample
import com.freemomo.domain.model.WordPhrase
import com.freemomo.domain.model.WordbookImportFormat
import com.freemomo.domain.model.WordbookImportPreview
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class SeedWordbookEnvelope(
    val id: String = "",
    val name: String = "",
    val category: String = "CUSTOM",
    val description: String = "",
    val author: String = "FreeMOMO User",
    val license: String = "Custom",
    val sortOrder: Int = 100,
    val words: List<VocabularyWord> = emptyList(),
    val chaptersBySpelling: Map<String, String> = emptyMap()
)

/**
 * Handles multi-format wordbook import & export (CSV, JSON, TXT, ZIP, Custom FreeMOMO JSON)
 * including charset detection, ECDICT/custom column mapping, duplicate detection, and error reporting.
 */
object WordbookFormatCodec {

    fun detectFormat(fileName: String, rawBytes: ByteArray): WordbookImportFormat {
        val lower = fileName.lowercase()
        if (lower.endsWith(".zip") || (rawBytes.size >= 4 &&
                rawBytes[0] == 0x50.toByte() && rawBytes[1] == 0x4B.toByte())
        ) {
            return WordbookImportFormat.ZIP
        }
        val decodedPreview = HashAndEncodingUtils.decodeWithAutoCharset(
            rawBytes.copyOfRange(0, minOf(rawBytes.size, 2048))
        ).content.trimStart()

        return when {
            lower.endsWith(".freemomo.json") -> WordbookImportFormat.CUSTOM_FREEMOMO
            lower.endsWith(".json") || decodedPreview.startsWith("{") || decodedPreview.startsWith("[") ->
                WordbookImportFormat.JSON
            lower.endsWith(".csv") -> WordbookImportFormat.CSV
            lower.endsWith(".txt") || lower.endsWith(".tsv") -> WordbookImportFormat.TXT
            decodedPreview.lineSequence().firstOrNull()?.contains(",") == true -> WordbookImportFormat.CSV
            else -> WordbookImportFormat.TXT
        }
    }

    fun parsePreview(
        fileName: String,
        rawBytes: ByteArray,
        existingSpellingsLower: Set<String>,
        mapping: FieldMappingConfig = FieldMappingConfig()
    ): WordbookImportPreview {
        val format = detectFormat(fileName, rawBytes)
        val baseBookName = fileName.substringBeforeLast('.').ifBlank { "导入词书" }

        if (format == WordbookImportFormat.ZIP) {
            return parseZipArchive(baseBookName, rawBytes, existingSpellingsLower, mapping)
        }

        val decoded = HashAndEncodingUtils.decodeWithAutoCharset(rawBytes)
        return when (format) {
            WordbookImportFormat.JSON, WordbookImportFormat.CUSTOM_FREEMOMO ->
                parseJsonText(baseBookName, decoded.content, decoded.detectedCharset, format, existingSpellingsLower)
            WordbookImportFormat.CSV ->
                parseCsvText(baseBookName, decoded.content, decoded.detectedCharset, existingSpellingsLower, mapping)
            WordbookImportFormat.TXT ->
                parseTxtLines(baseBookName, decoded.content, decoded.detectedCharset, existingSpellingsLower)
            WordbookImportFormat.ZIP -> error("Unreachable")
        }
    }

    private fun parseZipArchive(
        suggestedName: String,
        rawBytes: ByteArray,
        existingSpellingsLower: Set<String>,
        mapping: FieldMappingConfig
    ): WordbookImportPreview {
        val valid = LinkedHashMap<String, VocabularyWord>()
        val chapters = mutableMapOf<String, String>()
        val errors = mutableListOf<String>()
        var duplicates = 0
        var detectedCharset = "ZIP/UTF-8"
        var headers = emptyList<String>()

        ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && !entry.name.startsWith("__MACOSX")) {
                    val name = entry.name.substringAfterLast('/')
                    if (name.endsWith(".json", true) || name.endsWith(".csv", true) || name.endsWith(".txt", true)) {
                        val childBytes = HashAndEncodingUtils.readAllBytesBounded(zis)
                        val sub = parsePreview(name, childBytes, existingSpellingsLower, mapping)
                        detectedCharset = "ZIP (${sub.detectedCharset})"
                        if (headers.isEmpty()) headers = sub.headers
                        sub.validWords.forEach { w ->
                            val key = w.word.lowercase()
                            if (valid.containsKey(key)) {
                                duplicates++
                            } else {
                                valid[key] = w
                                sub.chaptersBySpelling[key]?.let { chapters[key] = it }
                            }
                        }
                        duplicates += sub.duplicateWordsCount
                        errors.addAll(sub.invalidRows.map { "[${entry.name}] $it" })
                    }
                }
                entry = zis.nextEntry
            }
        }

        if (valid.isEmpty() && errors.isEmpty()) {
            errors.add("ZIP 压缩包内未找到可识别的词书文件 (.json / .csv / .txt)")
        }

        return WordbookImportPreview(
            detectedFormat = WordbookImportFormat.ZIP,
            detectedCharset = detectedCharset,
            suggestedBookName = suggestedName,
            headers = headers,
            validWords = valid.values.toList(),
            chaptersBySpelling = chapters,
            duplicateWordsCount = duplicates,
            invalidRows = errors
        )
    }

    private fun parseJsonText(
        suggestedName: String,
        content: String,
        charset: String,
        format: WordbookImportFormat,
        existingSpellingsLower: Set<String>
    ): WordbookImportPreview {
        val chapters = mutableMapOf<String, String>()
        val errors = mutableListOf<String>()
        val dedup = LinkedHashMap<String, VocabularyWord>()
        var duplicates = 0
        var resolvedBookName = suggestedName

        runCatching {
            val root: JsonElement = EntityMappers.json.parseToJsonElement(content)
            val array: JsonArray = when (root) {
                is JsonArray -> root
                is JsonObject -> {
                    root["name"]?.jsonPrimitive?.content?.takeIf { it.isNotBlank() }?.let {
                        resolvedBookName = it
                    }
                    (root["chaptersBySpelling"] as? JsonObject)?.forEach { (spelling, value) ->
                        (value as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let {
                            chapters[spelling.lowercase()] = it
                        }
                    }
                    root["words"]?.jsonArray ?: JsonArray(emptyList())
                }
                else -> JsonArray(emptyList())
            }

            array.forEachIndexed { idx, element ->
                runCatching {
                    val obj = element.jsonObject
                    val spelling = (obj["word"] ?: obj["spelling"] ?: obj["headword"])
                        ?.jsonPrimitive?.content?.trim().orEmpty()
                    val zh = (obj["chineseDefinition"] ?: obj["translation"] ?: obj["meaning"] ?: obj["zh"])
                        ?.jsonPrimitive?.content?.trim().orEmpty()

                    if (spelling.isBlank() || zh.isBlank()) {
                        errors.add("第 ${idx + 1} 项缺少必填单词拼写或中文释义")
                        return@forEachIndexed
                    }

                    val wordObj = runCatching {
                        EntityMappers.json.decodeFromJsonElement(VocabularyWord.serializer(), obj)
                    }.getOrElse {
                        VocabularyWord(
                            id = "w_${spelling.lowercase().replace(Regex("[^a-z0-9]+"), "_")}",
                            word = spelling,
                            phoneticUk = obj["phoneticUk"]?.jsonPrimitive?.content.orEmpty(),
                            phoneticUs = (obj["phoneticUs"] ?: obj["phonetic"])?.jsonPrimitive?.content.orEmpty(),
                            partOfSpeech = obj["partOfSpeech"]?.jsonPrimitive?.content.orEmpty(),
                            chineseDefinition = zh,
                            englishDefinition = (obj["englishDefinition"] ?: obj["definition"])?.jsonPrimitive?.content.orEmpty(),
                            rootsAndAffixes = (obj["rootsAndAffixes"] ?: obj["roots"])?.jsonPrimitive?.content.orEmpty(),
                            difficulty = obj["difficulty"]?.jsonPrimitive?.content?.toIntOrNull()?.coerceIn(1, 10) ?: 5
                        )
                    }

                    val key = wordObj.word.lowercase()
                    ((obj["chapter"] ?: obj["chapterName"]) as? JsonPrimitive)?.contentOrNull
                        ?.trim()?.takeIf { it.isNotEmpty() }?.let { chapters[key] = it }
                    if (dedup.containsKey(key) || existingSpellingsLower.contains(key)) {
                        duplicates++
                    }
                    dedup[key] = wordObj.copy(
                        id = wordObj.id.ifBlank { "w_${key.replace(Regex("[^a-z0-9]+"), "_")}" }
                    )
                }.onFailure { e ->
                    errors.add("第 ${idx + 1} 项 JSON 解析失败: ${e.message}")
                }
            }
        }.onFailure { e ->
            errors.add("JSON 语法错误: ${e.message}")
        }

        return WordbookImportPreview(
            detectedFormat = format,
            detectedCharset = charset,
            suggestedBookName = resolvedBookName,
            headers = listOf("word", "phoneticUk", "phoneticUs", "chineseDefinition", "examples"),
            validWords = dedup.values.toList(),
            chaptersBySpelling = chapters,
            duplicateWordsCount = duplicates,
            invalidRows = errors
        )
    }

    private fun parseCsvText(
        suggestedName: String,
        content: String,
        charset: String,
        existingSpellingsLower: Set<String>,
        mapping: FieldMappingConfig
    ): WordbookImportPreview {
        val rows = parseCsvRecords(content)
        if (rows.isEmpty()) {
            return WordbookImportPreview(
                detectedFormat = WordbookImportFormat.CSV,
                detectedCharset = charset,
                suggestedBookName = suggestedName,
                headers = emptyList(),
                validWords = emptyList(),
                duplicateWordsCount = 0,
                invalidRows = listOf("CSV 文件为空")
            )
        }

        val firstRow = rows.first().map { it.trim() }
        val hasHeader = firstRow.any {
            val l = it.lowercase()
            l in setOf("word", "spelling", "单词", "translation", "释义", "meaning", "chinese", "phonetic")
        }
        val headers = if (hasHeader) firstRow else listOf("word", "translation", "phonetic", "example_en", "example_zh")
        val dataRows = if (hasHeader) rows.drop(1) else rows

        fun findColIndex(vararg candidates: String): Int {
            val lowered = headers.map { it.lowercase().trim() }
            for (cand in candidates) {
                val idx = lowered.indexOf(cand.lowercase().trim())
                if (idx >= 0) return idx
            }
            return -1
        }

        val wordIdx = findColIndex(mapping.wordColumn, "word", "spelling", "headword", "单词", "英文").takeIf { it >= 0 } ?: 0
        val zhIdx = findColIndex(mapping.chineseColumn, "translation", "chineseDefinition", "meaning", "zh", "释义", "中文").takeIf { it >= 0 } ?: 1
        val enDefIdx = findColIndex(mapping.englishDefColumn, "definition", "englishDefinition", "英文释义")
        val ukIdx = findColIndex(mapping.phoneticUkColumn, "phonetic_uk", "ukphone", "英音")
        val usIdx = findColIndex(mapping.phoneticUsColumn, "phonetic", "phonetic_us", "usphone", "音标", "美音")
        val posIdx = findColIndex(mapping.posColumn, "pos", "partOfSpeech", "词性")
        val exEnIdx = findColIndex(mapping.exampleEnColumn, "example_en", "sentence", "例句")
        val exZhIdx = findColIndex(mapping.exampleZhColumn, "example_zh", "sentence_zh", "例句翻译")
        val rootsIdx = findColIndex(mapping.rootsColumn, "roots", "rootsAndAffixes", "mnemonic", "词根", "助记")
        val diffIdx = findColIndex(mapping.difficultyColumn, "difficulty", "collins", "难度")
        val tagsIdx = findColIndex(mapping.tagsColumn, "tags", "tag", "标签")
        val chapterIdx = findColIndex("chapter", "chapterName", "unit", "章节", "单元")
        val exchangeIdx = findColIndex("exchange", "inflections", "词形")

        val chapters = mutableMapOf<String, String>()
        val dedup = LinkedHashMap<String, VocabularyWord>()
        val errors = mutableListOf<String>()
        var duplicates = 0

        dataRows.forEachIndexed { index, cols ->
            val lineNum = if (hasHeader) index + 2 else index + 1
            if (cols.all { it.isBlank() }) return@forEachIndexed

            val spelling = cols.getOrNull(wordIdx)?.trim().orEmpty()
            val zh = cols.getOrNull(zhIdx)?.trim()?.replace("\\n", "\n").orEmpty()
            if (spelling.isBlank() || zh.isBlank()) {
                errors.add("第 $lineNum 行缺少单词拼写或中文释义")
                return@forEachIndexed
            }

            val exEn = cols.getOrNull(exEnIdx)?.trim().orEmpty()
            val exZh = cols.getOrNull(exZhIdx)?.trim().orEmpty()
            val examples = if (exEn.isNotBlank()) {
                listOf(WordExample(english = exEn, chinese = exZh, highlightWord = spelling))
            } else {
                emptyList()
            }

            val rawDiff = cols.getOrNull(diffIdx)?.trim()?.toIntOrNull()
            // In ECDICT, collins star 5 = easiest, 1 = hardest; if column is 'collins', invert 1..5 -> 8..2
            val isCollins = diffIdx >= 0 && headers.getOrNull(diffIdx)?.equals("collins", true) == true
            val normalizedDiff = when {
                rawDiff == null -> 5
                isCollins && rawDiff in 1..5 -> (11 - rawDiff * 2).coerceIn(1, 10)
                else -> rawDiff.coerceIn(1, 10)
            }

            val tags = cols.getOrNull(tagsIdx)?.split(Regex("[,;\\s]+"))?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
            val key = spelling.lowercase()
            cols.getOrNull(chapterIdx)?.trim()?.takeIf { it.isNotEmpty() }?.let { chapters[key] = it }
            if (dedup.containsKey(key) || existingSpellingsLower.contains(key)) {
                duplicates++
            }
            dedup[key] = VocabularyWord(
                id = "w_${key.replace(Regex("[^a-z0-9]+"), "_")}",
                word = spelling,
                phoneticUk = cols.getOrNull(ukIdx)?.trim()?.removeSurrounding("[", "]").orEmpty(),
                phoneticUs = cols.getOrNull(usIdx)?.trim()?.removeSurrounding("[", "]").orEmpty(),
                partOfSpeech = cols.getOrNull(posIdx)?.trim().orEmpty(),
                chineseDefinition = zh,
                englishDefinition = cols.getOrNull(enDefIdx)?.trim()?.replace("\\n", "\n").orEmpty(),
                examples = examples,
                phrases = emptyList(),
                rootsAndAffixes = cols.getOrNull(rootsIdx)?.trim().orEmpty(),
                inflections = cols.getOrNull(exchangeIdx)?.trim().orEmpty(),
                difficulty = normalizedDiff,
                tags = tags
            )
        }

        return WordbookImportPreview(
            detectedFormat = WordbookImportFormat.CSV,
            detectedCharset = charset,
            suggestedBookName = suggestedName,
            headers = headers,
            validWords = dedup.values.toList(),
            chaptersBySpelling = chapters,
            duplicateWordsCount = duplicates,
            invalidRows = errors
        )
    }

    private fun parseTxtLines(
        suggestedName: String,
        content: String,
        charset: String,
        existingSpellingsLower: Set<String>
    ): WordbookImportPreview {
        val dedup = LinkedHashMap<String, VocabularyWord>()
        val errors = mutableListOf<String>()
        var duplicates = 0

        content.lineSequence().forEachIndexed { idx, rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) return@forEachIndexed

            val parts = when {
                line.contains("\t") -> line.split("\t").map { it.trim() }
                line.contains(" - ") -> line.split(" - ", limit = 2).map { it.trim() }
                line.contains("｜") -> line.split("｜").map { it.trim() }
                line.contains("|") -> line.split("|").map { it.trim() }
                else -> line.split(Regex("\\s{2,}"), limit = 2).map { it.trim() }
            }

            if (parts.size < 2 || parts[0].isBlank() || parts[1].isBlank()) {
                errors.add("第 ${idx + 1} 行无法按“单词 + 释义”分隔: $line")
                return@forEachIndexed
            }

            val spelling = parts[0]
            val zh = parts[1]
            val phonetic = parts.getOrNull(2)?.removeSurrounding("[", "]")?.removeSurrounding("/", "/").orEmpty()
            val key = spelling.lowercase()
            if (dedup.containsKey(key) || existingSpellingsLower.contains(key)) {
                duplicates++
            }
            dedup[key] = VocabularyWord(
                id = "w_${key.replace(Regex("[^a-z0-9]+"), "_")}",
                word = spelling,
                phoneticUs = phonetic,
                chineseDefinition = zh,
                difficulty = 5
            )
        }

        return WordbookImportPreview(
            detectedFormat = WordbookImportFormat.TXT,
            detectedCharset = charset,
            suggestedBookName = suggestedName,
            headers = listOf("word", "chineseDefinition", "phonetic"),
            validWords = dedup.values.toList(),
            duplicateWordsCount = duplicates,
            invalidRows = errors
        )
    }

    /**
     * RFC-4180 compliant CSV parser handling quoted multi-line cells and escaped quotes.
     */
    fun parseCsvRecords(csvContent: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        var currentRow = mutableListOf<String>()
        val currentField = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < csvContent.length) {
            val ch = csvContent[i]
            when {
                inQuotes -> {
                    if (ch == '"') {
                        if (i + 1 < csvContent.length && csvContent[i + 1] == '"') {
                            currentField.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        currentField.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    currentRow.add(currentField.toString())
                    currentField.clear()
                }
                ch == '\r' -> {
                    if (i + 1 < csvContent.length && csvContent[i + 1] == '\n') i++
                    currentRow.add(currentField.toString())
                    currentField.clear()
                    rows.add(currentRow)
                    currentRow = mutableListOf()
                }
                ch == '\n' -> {
                    currentRow.add(currentField.toString())
                    currentField.clear()
                    rows.add(currentRow)
                    currentRow = mutableListOf()
                }
                else -> currentField.append(ch)
            }
            i++
        }
        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            rows.add(currentRow)
        }
        return rows
    }

    fun exportWords(
        bookName: String,
        words: List<VocabularyWord>,
        format: WordbookImportFormat,
        chaptersBySpelling: Map<String, String> = emptyMap()
    ): ByteArray {
        return when (format) {
            WordbookImportFormat.JSON, WordbookImportFormat.CUSTOM_FREEMOMO -> {
                val envelope = SeedWordbookEnvelope(
                    id = "export_${System.currentTimeMillis()}",
                    name = bookName,
                    category = "CUSTOM",
                    words = words,
                    chaptersBySpelling = chaptersBySpelling
                )
                EntityMappers.prettyJson.encodeToString(envelope).toByteArray(Charsets.UTF_8)
            }
            WordbookImportFormat.CSV -> buildCsvBytes(words)
            WordbookImportFormat.TXT -> {
                val txt = buildString {
                    words.forEach { w ->
                        val cleanZh = w.chineseDefinition.replace("\n", "；")
                        val phon = w.phoneticUs.ifBlank { w.phoneticUk }
                        if (phon.isNotBlank()) {
                            append("${w.word}\t$cleanZh\t[$phon]\n")
                        } else {
                            append("${w.word}\t$cleanZh\n")
                        }
                    }
                }
                txt.toByteArray(Charsets.UTF_8)
            }
            WordbookImportFormat.ZIP -> {
                val baos = ByteArrayOutputStream()
                ZipOutputStream(baos).use { zos ->
                    zos.putNextEntry(ZipEntry("wordbook.json"))
                    zos.write(exportWords(bookName, words, WordbookImportFormat.JSON, chaptersBySpelling))
                    zos.closeEntry()

                    zos.putNextEntry(ZipEntry("wordbook.csv"))
                    zos.write(buildCsvBytes(words))
                    zos.closeEntry()
                }
                baos.toByteArray()
            }
        }
    }

    private fun buildCsvBytes(words: List<VocabularyWord>): ByteArray {
        fun esc(s: String): String {
            val needsQuotes = s.contains(',') || s.contains('"') || s.contains('\n') || s.contains('\r')
            return if (needsQuotes) "\"${s.replace("\"", "\"\"")}\"" else s
        }
        val sb = StringBuilder()
        sb.append("word,phonetic_uk,phonetic,pos,translation,definition,example_en,example_zh,roots,difficulty,tags\n")
        words.forEach { w ->
            val ex0 = w.examples.firstOrNull()
            val row = listOf(
                esc(w.word),
                esc(w.phoneticUk),
                esc(w.phoneticUs),
                esc(w.partOfSpeech),
                esc(w.chineseDefinition),
                esc(w.englishDefinition),
                esc(ex0?.english.orEmpty()),
                esc(ex0?.chinese.orEmpty()),
                esc(w.rootsAndAffixes),
                w.difficulty.toString(),
                esc(w.tags.joinToString(","))
            )
            sb.append(row.joinToString(",")).append('\n')
        }
        return sb.toString().toByteArray(Charsets.UTF_8)
    }
}
