package com.example.engine

import android.content.Context
import android.util.Xml
import com.example.data.model.EpgChannelEntity
import com.example.data.model.EpgProgrammeEntity
import com.example.data.model.EpgSourceEntity
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser

data class SourceMergeResult(
    val sourceId: Long,
    val success: Boolean,
    val channelsAdded: Int,
    val programmesAdded: Int,
    val errorMessage: String? = null,
)

data class FullMergeResult(
    val sourceResults: List<SourceMergeResult>,
    val channelsIndex: List<EpgChannelEntity>,
    val programmesIndex: List<EpgProgrammeEntity>,
    val totalChannels: Int,
    val totalProgrammes: Int,
    val gzipFileSizeBytes: Long,
    val xmlFileSizeBytes: Long,
    val succeededCount: Int,
    val completedAt: Long,
)

class XmltvMergerEngine(
    private val context: Context,
    private val okHttpClient: OkHttpClient = defaultHttpClient(),
) {

    fun epgDirectory(): File {
        val dir = File(context.filesDir, "epg")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun mergedGzipFile(): File = File(epgDirectory(), "epg.xml.gz")
    fun mergedXmlFile(): File = File(epgDirectory(), "epg.xml")

    suspend fun mergeSources(
        sources: List<EpgSourceEntity>,
        onProgress: (sourceName: String, index: Int, total: Int, status: String) -> Unit,
    ): FullMergeResult = withContext(Dispatchers.IO) {
        val dir = epgDirectory()
        val tempXml = File(dir, "epg.xml.tmp")
        val tempGzip = File(dir, "epg.xml.gz.tmp")

        val seenChannelIds = HashSet<String>(4096)
        val seenProgrammes = HashSet<Long>(65536)
        val channelMap = LinkedHashMap<String, EpgChannelEntity>(2048)
        val channelProgrammeCounts = HashMap<String, Int>(2048)
        val indexedProgrammesPerChannel = HashMap<String, Int>(2048)
        val indexedProgrammes = ArrayList<EpgProgrammeEntity>(8192)

        val now = System.currentTimeMillis()
        // Keep programmes that ended no more than 4 hours ago for player catchup/time-shift
        val keepWindowStart = now - TimeUnit.HOURS.toMillis(4)
        // Index upcoming 36 hours into Room for fast in-app browsing
        val indexWindowEnd = now + TimeUnit.HOURS.toMillis(36)

        val sourceResults = mutableListOf<SourceMergeResult>()
        var totalProgrammesWritten = 0

        val xmlOut = BufferedOutputStream(FileOutputStream(tempXml), 32 * 1024)
        val gzipOut = GZIPOutputStream(BufferedOutputStream(FileOutputStream(tempGzip), 32 * 1024))
        val dualWriter = BufferedWriter(
            OutputStreamWriter(DualOutputStream(xmlOut, gzipOut), StandardCharsets.UTF_8),
            32 * 1024,
        )

        try {
            dualWriter.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            dualWriter.write("<tv generator-info-name=\"EPG Cloud Ex-YU Merger\">\n")

            sources.forEachIndexed { idx, source ->
                ensureActive()
                onProgress(source.name, idx + 1, sources.size, "Preuzimanje ${source.name}…")

                val result = fetchAndStreamSource(
                    source = source,
                    writer = dualWriter,
                    seenChannelIds = seenChannelIds,
                    seenProgrammes = seenProgrammes,
                    channelMap = channelMap,
                    channelProgrammeCounts = channelProgrammeCounts,
                    indexedProgrammesPerChannel = indexedProgrammesPerChannel,
                    indexedProgrammes = indexedProgrammes,
                    keepWindowStart = keepWindowStart,
                    indexWindowEnd = indexWindowEnd,
                    onParsing = {
                        onProgress(source.name, idx + 1, sources.size, "Spajanje kanala (${source.countryCode})…")
                    },
                )
                sourceResults.add(result)
                totalProgrammesWritten += result.programmesAdded
            }

            dualWriter.write("</tv>\n")
            dualWriter.flush()
        } catch (e: Exception) {
            runCatching { dualWriter.close() }
            tempXml.delete()
            tempGzip.delete()
            throw e
        }

        dualWriter.close()

        val succeededCount = sourceResults.count { it.success }
        val finalXml = mergedXmlFile()
        val finalGzip = mergedGzipFile()

        if (succeededCount > 0) {
            if (finalXml.exists()) finalXml.delete()
            if (finalGzip.exists()) finalGzip.delete()
            tempXml.renameTo(finalXml)
            tempGzip.renameTo(finalGzip)
        } else {
            tempXml.delete()
            tempGzip.delete()
        }

        val finalChannels = channelMap.values.map { ch ->
            ch.copy(programmeCount = channelProgrammeCounts[ch.channelId] ?: 0)
        }

        FullMergeResult(
            sourceResults = sourceResults,
            channelsIndex = finalChannels,
            programmesIndex = indexedProgrammes,
            totalChannels = finalChannels.size,
            totalProgrammes = totalProgrammesWritten,
            gzipFileSizeBytes = if (finalGzip.exists()) finalGzip.length() else 0L,
            xmlFileSizeBytes = if (finalXml.exists()) finalXml.length() else 0L,
            succeededCount = succeededCount,
            completedAt = System.currentTimeMillis(),
        )
    }

    private fun fetchAndStreamSource(
        source: EpgSourceEntity,
        writer: BufferedWriter,
        seenChannelIds: HashSet<String>,
        seenProgrammes: HashSet<Long>,
        channelMap: LinkedHashMap<String, EpgChannelEntity>,
        channelProgrammeCounts: HashMap<String, Int>,
        indexedProgrammesPerChannel: HashMap<String, Int>,
        indexedProgrammes: ArrayList<EpgProgrammeEntity>,
        keepWindowStart: Long,
        indexWindowEnd: Long,
        onParsing: () -> Unit,
    ): SourceMergeResult {
        return try {
            val request = Request.Builder()
                .url(source.url.trim())
                .header("User-Agent", "EPGCloud-Android/1.0 (+XMLTV)")
                .header("Accept-Encoding", "identity")
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    return SourceMergeResult(
                        sourceId = source.id,
                        success = false,
                        channelsAdded = 0,
                        programmesAdded = 0,
                        errorMessage = "HTTP ${response.code}: ${response.message}",
                    )
                }
                val bodyStream = response.body?.byteStream()
                    ?: return SourceMergeResult(
                        sourceId = source.id,
                        success = false,
                        channelsAdded = 0,
                        programmesAdded = 0,
                        errorMessage = "Prazan odgovor poslužitelja",
                    )

                onParsing()
                val xmlInputStream = openMaybeGzipStream(bodyStream)
                xmlInputStream.use { stream ->
                    parseAndEmitXmltv(
                        inputStream = stream,
                        source = source,
                        writer = writer,
                        seenChannelIds = seenChannelIds,
                        seenProgrammes = seenProgrammes,
                        channelMap = channelMap,
                        channelProgrammeCounts = channelProgrammeCounts,
                        indexedProgrammesPerChannel = indexedProgrammesPerChannel,
                        indexedProgrammes = indexedProgrammes,
                        keepWindowStart = keepWindowStart,
                        indexWindowEnd = indexWindowEnd,
                    )
                }
            }
        } catch (e: Exception) {
            SourceMergeResult(
                sourceId = source.id,
                success = false,
                channelsAdded = 0,
                programmesAdded = 0,
                errorMessage = e.localizedMessage ?: e.javaClass.simpleName,
            )
        }
    }

    private fun parseAndEmitXmltv(
        inputStream: InputStream,
        source: EpgSourceEntity,
        writer: BufferedWriter,
        seenChannelIds: HashSet<String>,
        seenProgrammes: HashSet<Long>,
        channelMap: LinkedHashMap<String, EpgChannelEntity>,
        channelProgrammeCounts: HashMap<String, Int>,
        indexedProgrammesPerChannel: HashMap<String, Int>,
        indexedProgrammes: ArrayList<EpgProgrammeEntity>,
        keepWindowStart: Long,
        indexWindowEnd: Long,
    ): SourceMergeResult {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(inputStream, null)

        var channelsAdded = 0
        var programmesAdded = 0

        var eventType = parser.eventType
        while (eventType != XmlPullParser.END_DOCUMENT) {
            if (eventType == XmlPullParser.START_TAG) {
                when (parser.name) {
                    "channel" -> {
                        val added = processChannelElement(
                            parser = parser,
                            countryCode = source.countryCode,
                            writer = writer,
                            seenChannelIds = seenChannelIds,
                            channelMap = channelMap,
                        )
                        if (added) channelsAdded++
                    }

                    "programme" -> {
                        val added = processProgrammeElement(
                            parser = parser,
                            writer = writer,
                            seenProgrammes = seenProgrammes,
                            channelProgrammeCounts = channelProgrammeCounts,
                            indexedProgrammesPerChannel = indexedProgrammesPerChannel,
                            indexedProgrammes = indexedProgrammes,
                            keepWindowStart = keepWindowStart,
                            indexWindowEnd = indexWindowEnd,
                        )
                        if (added) programmesAdded++
                    }
                }
            }
            eventType = parser.next()
        }

        return SourceMergeResult(
            sourceId = source.id,
            success = true,
            channelsAdded = channelsAdded,
            programmesAdded = programmesAdded,
        )
    }

    private fun processChannelElement(
        parser: XmlPullParser,
        countryCode: String,
        writer: BufferedWriter,
        seenChannelIds: HashSet<String>,
        channelMap: LinkedHashMap<String, EpgChannelEntity>,
    ): Boolean {
        val channelId = parser.getAttributeValue(null, "id")?.trim().orEmpty()
        var displayName = ""
        var iconUrl: String? = null
        val extraDisplayNames = mutableListOf<String>()

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.name) {
                        "display-name" -> {
                            val text = readElementText(parser).trim()
                            depth-- // readElementText consumes END_TAG
                            if (text.isNotEmpty()) {
                                if (displayName.isEmpty()) displayName = text
                                extraDisplayNames.add(text)
                            }
                        }

                        "icon" -> {
                            val src = parser.getAttributeValue(null, "src")
                            if (!src.isNullOrBlank() && iconUrl == null) {
                                iconUrl = src.trim()
                            }
                        }
                    }
                }

                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        if (channelId.isEmpty() || !seenChannelIds.add(channelId)) {
            return false
        }

        val safeName = displayName.ifEmpty { channelId }
        channelMap[channelId] = EpgChannelEntity(
            channelId = channelId,
            displayName = safeName,
            countryCode = countryCode,
            iconUrl = iconUrl,
        )

        writer.write("  <channel id=\"")
        writer.write(escapeXml(channelId))
        writer.write("\">\n")
        if (extraDisplayNames.isEmpty()) {
            writer.write("    <display-name>")
            writer.write(escapeXml(safeName))
            writer.write("</display-name>\n")
        } else {
            extraDisplayNames.distinct().take(3).forEach { name ->
                writer.write("    <display-name>")
                writer.write(escapeXml(name))
                writer.write("</display-name>\n")
            }
        }
        if (!iconUrl.isNullOrBlank()) {
            writer.write("    <icon src=\"")
            writer.write(escapeXml(iconUrl))
            writer.write("\" />\n")
        }
        writer.write("  </channel>\n")
        return true
    }

    private fun processProgrammeElement(
        parser: XmlPullParser,
        writer: BufferedWriter,
        seenProgrammes: HashSet<Long>,
        channelProgrammeCounts: HashMap<String, Int>,
        indexedProgrammesPerChannel: HashMap<String, Int>,
        indexedProgrammes: ArrayList<EpgProgrammeEntity>,
        keepWindowStart: Long,
        indexWindowEnd: Long,
    ): Boolean {
        val channelId = parser.getAttributeValue(null, "channel")?.trim().orEmpty()
        val startRaw = parser.getAttributeValue(null, "start")?.trim().orEmpty()
        val stopRaw = parser.getAttributeValue(null, "stop")?.trim().orEmpty()

        var title = ""
        var titleLang: String? = null
        var subTitle: String? = null
        var desc: String? = null
        var category: String? = null

        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (parser.name) {
                        "title" -> {
                            val lang = parser.getAttributeValue(null, "lang")
                            val text = readElementText(parser).trim()
                            depth--
                            if (title.isEmpty() && text.isNotEmpty()) {
                                title = text
                                titleLang = lang
                            }
                        }

                        "sub-title" -> {
                            val text = readElementText(parser).trim()
                            depth--
                            if (subTitle == null && text.isNotEmpty()) subTitle = text
                        }

                        "desc" -> {
                            val text = readElementText(parser).trim()
                            depth--
                            if (desc == null && text.isNotEmpty()) desc = text
                        }

                        "category" -> {
                            val text = readElementText(parser).trim()
                            depth--
                            if (category == null && text.isNotEmpty()) category = text
                        }
                    }
                }

                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }

        if (channelId.isEmpty() || startRaw.isEmpty() || title.isEmpty()) return false

        val startMillis = XmltvDateParser.parseToUtcMillis(startRaw)
        val stopMillis = XmltvDateParser.parseToUtcMillis(stopRaw)
            ?: startMillis?.plus(TimeUnit.MINUTES.toMillis(60))

        // Drop already expired programmes older than keepWindowStart
        if (stopMillis != null && stopMillis < keepWindowStart) {
            return false
        }

        // Deduplicate by (channelId, startRaw) hash
        val dedupHash = 31L * channelId.hashCode().toLong() + startRaw.hashCode().toLong()
        if (!seenProgrammes.add(dedupHash)) {
            return false
        }

        writer.write("  <programme start=\"")
        writer.write(escapeXml(startRaw))
        if (stopRaw.isNotEmpty()) {
            writer.write("\" stop=\"")
            writer.write(escapeXml(stopRaw))
        }
        writer.write("\" channel=\"")
        writer.write(escapeXml(channelId))
        writer.write("\">\n")
        writer.write("    <title")
        if (!titleLang.isNullOrBlank()) {
            writer.write(" lang=\"")
            writer.write(escapeXml(titleLang))
            writer.write("\"")
        }
        writer.write(">")
        writer.write(escapeXml(title))
        writer.write("</title>\n")
        if (!subTitle.isNullOrBlank()) {
            writer.write("    <sub-title>")
            writer.write(escapeXml(subTitle))
            writer.write("</sub-title>\n")
        }
        if (!desc.isNullOrBlank()) {
            writer.write("    <desc>")
            writer.write(escapeXml(desc))
            writer.write("</desc>\n")
        }
        if (!category.isNullOrBlank()) {
            writer.write("    <category>")
            writer.write(escapeXml(category))
            writer.write("</category>\n")
        }
        writer.write("  </programme>\n")

        channelProgrammeCounts[channelId] = (channelProgrammeCounts[channelId] ?: 0) + 1

        // Index a clean slice into Room for instant UI preview
        if (startMillis != null && stopMillis != null && startMillis <= indexWindowEnd) {
            val countForChannel = indexedProgrammesPerChannel[channelId] ?: 0
            if (countForChannel < MAX_INDEXED_PROGRAMMES_PER_CHANNEL && indexedProgrammes.size < MAX_TOTAL_INDEXED_PROGRAMMES) {
                indexedProgrammesPerChannel[channelId] = countForChannel + 1
                indexedProgrammes.add(
                    EpgProgrammeEntity(
                        channelId = channelId,
                        title = title,
                        description = desc?.take(280),
                        startUtcMillis = startMillis,
                        stopUtcMillis = stopMillis,
                    )
                )
            }
        }

        return true
    }

    private fun readElementText(parser: XmlPullParser): String {
        val sb = StringBuilder()
        var depth = 1
        while (depth > 0) {
            when (parser.next()) {
                XmlPullParser.TEXT, XmlPullParser.CDSECT -> sb.append(parser.text.orEmpty())
                XmlPullParser.START_TAG -> depth++
                XmlPullParser.END_TAG -> depth--
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        return sb.toString()
    }

    private fun openMaybeGzipStream(raw: InputStream): InputStream {
        val buffered = BufferedInputStream(raw, 16 * 1024)
        buffered.mark(2)
        val b1 = buffered.read()
        val b2 = buffered.read()
        buffered.reset()
        return if (b1 == 0x1f && b2 == 0x8b) {
            GZIPInputStream(buffered, 16 * 1024)
        } else {
            buffered
        }
    }

    private fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length + 8)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch.code >= 0x20 || ch == '\n' || ch == '\r' || ch == '\t') {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    private class DualOutputStream(
        private val first: java.io.OutputStream,
        private val second: java.io.OutputStream,
    ) : java.io.OutputStream() {
        override fun write(b: Int) {
            first.write(b)
            second.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            first.write(b, off, len)
            second.write(b, off, len)
        }

        override fun flush() {
            first.flush()
            second.flush()
        }

        override fun close() {
            var firstEx: Throwable? = null
            try {
                first.close()
            } catch (t: Throwable) {
                firstEx = t
            }
            try {
                second.close()
            } catch (t: Throwable) {
                if (firstEx != null) t.addSuppressed(firstEx)
                throw t
            }
            if (firstEx != null) throw firstEx
        }
    }

    companion object {
        private const val MAX_INDEXED_PROGRAMMES_PER_CHANNEL = 10
        private const val MAX_TOTAL_INDEXED_PROGRAMMES = 12_000

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
