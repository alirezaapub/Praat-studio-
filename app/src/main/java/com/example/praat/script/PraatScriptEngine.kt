package com.example.praat.script

import com.example.praat.engine.NativePraatBridge
import com.example.praat.model.*
import kotlin.math.*

class PraatScriptEngine(
    private val getObjects: () -> List<PraatObject>,
    private val addObject: (PraatObject) -> Unit,
    private val removeObjectById: (Int) -> Unit,
    private val nextId: () -> Int,
    private val appendInfo: (String) -> Unit,
    private val clearInfo: () -> Unit
) {
    private val numVars = mutableMapOf<String, Double>()
    private val strVars = mutableMapOf<String, String>()
    private val selectedIds = mutableListOf<Int>()

    fun execute(scriptText: String, initialSelectedIds: List<Int>): String {
        numVars.clear()
        strVars.clear()
        selectedIds.clear()
        selectedIds.addAll(initialSelectedIds)

        val lines = scriptText.lines().map { it.trim() }
        val log = StringBuilder()

        fun logOut(msg: String) {
            log.appendLine(msg)
            appendInfo(msg)
        }

        runBlock(lines, 0, lines.size, ::logOut)
        return log.toString()
    }

    private fun runBlock(lines: List<String>, start: Int, end: Int, logOut: (String) -> Unit) {
        var i = start
        while (i < end) {
            val line = lines[i]
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) {
                i++
                continue
            }

            if (line.startsWith("for ")) {
                val endIdx = findMatchingEnd(lines, i + 1, end, "for ", "endfor")
                val header = line.removePrefix("for ").trim()
                val fromMatch = Regex("""(\w+)\s+from\s+(.+?)\s+to\s+(.+)""").find(header)
                val toOnlyMatch = Regex("""(\w+)\s+to\s+(.+)""").find(header)
                val varName: String
                val fromVal: Int
                val toVal: Int
                if (fromMatch != null) {
                    varName = fromMatch.groupValues[1]
                    fromVal = evalNumber(fromMatch.groupValues[2]).roundToInt()
                    toVal = evalNumber(fromMatch.groupValues[3]).roundToInt()
                } else if (toOnlyMatch != null) {
                    varName = toOnlyMatch.groupValues[1]
                    fromVal = 1
                    toVal = evalNumber(toOnlyMatch.groupValues[2]).roundToInt()
                } else {
                    logOut("Syntax error in for loop: $line")
                    i = endIdx + 1
                    continue
                }
                for (v in fromVal..toVal) {
                    numVars[varName] = v.toDouble()
                    runBlock(lines, i + 1, endIdx, logOut)
                }
                i = endIdx + 1
                continue
            }

            if (line.startsWith("if ")) {
                val endIdx = findMatchingEnd(lines, i + 1, end, "if ", "endif")
                val elseIdx = findElse(lines, i + 1, endIdx)
                val cond = evalCondition(line.removePrefix("if ").trim())
                if (cond) {
                    runBlock(lines, i + 1, elseIdx ?: endIdx, logOut)
                } else if (elseIdx != null) {
                    runBlock(lines, elseIdx + 1, endIdx, logOut)
                }
                i = endIdx + 1
                continue
            }

            executeLine(line, logOut)
            i++
        }
    }

    private fun findMatchingEnd(lines: List<String>, start: Int, end: Int, openKw: String, closeKw: String): Int {
        var depth = 1
        var idx = start
        while (idx < end) {
            if (lines[idx].startsWith(openKw)) depth++
            else if (lines[idx] == closeKw) {
                depth--
                if (depth == 0) return idx
            }
            idx++
        }
        return end
    }

    private fun findElse(lines: List<String>, start: Int, end: Int): Int? {
        var depth = 0
        for (idx in start until end) {
            if (lines[idx].startsWith("if ")) depth++
            else if (lines[idx] == "endif") depth--
            else if (lines[idx] == "else" && depth == 0) return idx
        }
        return null
    }

    private fun executeLine(raw: String, logOut: (String) -> Unit) {
        val line = raw.trim()
        when {
            line == "clearinfo" -> clearInfo()
            line.startsWith("writeInfoLine:") -> {
                clearInfo()
                logOut(evalStringArgs(line.removePrefix("writeInfoLine:")))
            }
            line.startsWith("appendInfoLine:") -> {
                logOut(evalStringArgs(line.removePrefix("appendInfoLine:")))
            }
            line.startsWith("printline ") -> {
                logOut(evalStringArgs(line.removePrefix("printline ")))
            }
            line.startsWith("selectObject:") -> {
                val arg = line.removePrefix("selectObject:").trim()
                selectedIds.clear()
                resolveObjectSelection(arg)?.let { selectedIds.add(it.id) }
            }
            line.startsWith("plusObject:") -> {
                val arg = line.removePrefix("plusObject:").trim()
                resolveObjectSelection(arg)?.let { if (!selectedIds.contains(it.id)) selectedIds.add(it.id) }
            }
            line == "Remove" -> {
                selectedIds.toList().forEach { removeObjectById(it) }
                selectedIds.clear()
            }
            line.contains("$ =") -> {
                val idx = line.indexOf("$ =")
                val varName = line.substring(0, idx).trim()
                val expr = line.substring(idx + 3).trim()
                strVars[varName] = evalString(expr)
            }
            line.contains("=") && !line.startsWith("Create ") && !line.startsWith("To ") -> {
                val idx = line.indexOf('=')
                val varName = line.substring(0, idx).trim()
                val expr = line.substring(idx + 1).trim()
                if (expr.contains(":")) {
                    val valNum = evalCommandNumber(expr)
                    numVars[varName] = valNum
                } else {
                    numVars[varName] = evalNumber(expr)
                }
            }
            else -> runCommand(line, logOut)
        }
    }

    private fun resolveObjectSelection(arg: String): PraatObject? {
        val clean = evalString(arg).trim()
        val idNum = clean.toIntOrNull()
        val objs = getObjects()
        if (idNum != null) return objs.firstOrNull { it.id == idNum }
        val parts = clean.split(" ", limit = 2)
        return if (parts.size == 2) {
            objs.lastOrNull { it.type.badge.equals(parts[0], true) && it.name.equals(parts[1], true) }
        } else {
            objs.lastOrNull { it.name.equals(clean, true) }
        }
    }

    private fun runCommand(line: String, logOut: (String) -> Unit) {
        val colonIdx = line.indexOf(':')
        val cmdName = (if (colonIdx >= 0) line.substring(0, colonIdx) else line).trim()
        val args = if (colonIdx >= 0) splitArgs(line.substring(colonIdx + 1)) else emptyList()

        val activeSound = getObjects().filterIsInstance<SoundObject>().firstOrNull { it.id in selectedIds }
            ?: getObjects().filterIsInstance<SoundObject>().lastOrNull()

        when {
            cmdName.startsWith("Create Sound from formula") -> {
                val name = evalString(args.getOrNull(0) ?: "\"formula\"")
                val endTime = evalNumber(args.getOrNull(3) ?: "1.0")
                val sr = evalNumber(args.getOrNull(4) ?: "44100").toInt().coerceIn(8000, 96000)
                val formula = evalString(args.getOrNull(5) ?: "\"0.5 * sin(2 * pi * 440 * x)\"")
                val samples = NativePraatBridge.synthesizeFromFormula(formula, endTime, sr)
                if (samples.isNotEmpty()) {
                    val obj = SoundObject(nextId(), name, sr, samples)
                    addObject(obj)
                    selectedIds.clear()
                    selectedIds.add(obj.id)
                    logOut("Created Sound $name (${obj.id})")
                }
            }
            cmdName.startsWith("Create Sound as vowel") -> {
                val name = evalString(args.getOrNull(0) ?: "\"vowel\"")
                val dur = evalNumber(args.getOrNull(1) ?: "0.5")
                val f0 = evalNumber(args.getOrNull(2) ?: "130")
                val f1 = evalNumber(args.getOrNull(3) ?: "730")
                val f2 = evalNumber(args.getOrNull(4) ?: "1090")
                val f3 = evalNumber(args.getOrNull(5) ?: "2440")
                val samples = NativePraatBridge.synthesizeVowel(f0, f1, f2, f3, 3400.0, dur, 44100)
                val obj = SoundObject(nextId(), name, 44100, samples)
                addObject(obj)
                selectedIds.clear()
                selectedIds.add(obj.id)
                logOut("Created Vowel Sound $name (${obj.id})")
            }
            cmdName.startsWith("To Pitch") && activeSound != null -> {
                val dt = evalNumber(args.getOrNull(0) ?: "0.0")
                val floor = evalNumber(args.getOrNull(1) ?: "75.0")
                val ceiling = evalNumber(args.getOrNull(2) ?: "600.0")
                val pitch = NativePraatBridge.computePitch(nextId(), activeSound, dt, floor, ceiling)
                addObject(pitch)
                selectedIds.clear()
                selectedIds.add(pitch.id)
                logOut("Created Pitch ${pitch.name} (${pitch.id})")
            }
            cmdName.startsWith("To Formant (burg)") && activeSound != null -> {
                val dt = evalNumber(args.getOrNull(0) ?: "0.0")
                val maxF = evalNumber(args.getOrNull(1) ?: "5").toInt()
                val maxHz = evalNumber(args.getOrNull(2) ?: "5500.0")
                val win = evalNumber(args.getOrNull(3) ?: "0.025")
                val pre = evalNumber(args.getOrNull(4) ?: "50.0")
                val fmt = NativePraatBridge.computeFormantBurg(nextId(), activeSound, dt, maxF, maxHz, win, pre)
                addObject(fmt)
                selectedIds.clear()
                selectedIds.add(fmt.id)
                logOut("Created Formant ${fmt.name} (${fmt.id})")
            }
            cmdName.startsWith("To Intensity") && activeSound != null -> {
                val minP = evalNumber(args.getOrNull(0) ?: "100.0")
                val dt = evalNumber(args.getOrNull(1) ?: "0.0")
                val inten = NativePraatBridge.computeIntensity(nextId(), activeSound, minP, dt, true)
                addObject(inten)
                selectedIds.clear()
                selectedIds.add(inten.id)
                logOut("Created Intensity ${inten.name} (${inten.id})")
            }
            cmdName.startsWith("To Spectrogram") && activeSound != null -> {
                val win = evalNumber(args.getOrNull(0) ?: "0.005")
                val maxF = evalNumber(args.getOrNull(1) ?: "5000.0")
                val dt = evalNumber(args.getOrNull(2) ?: "0.002")
                val df = evalNumber(args.getOrNull(3) ?: "20.0")
                val spec = NativePraatBridge.computeSpectrogram(nextId(), activeSound, win, maxF, dt, df)
                addObject(spec)
                selectedIds.clear()
                selectedIds.add(spec.id)
                logOut("Created Spectrogram ${spec.name} (${spec.id})")
            }
            cmdName.startsWith("To TextGrid") && activeSound != null -> {
                val tierSpec = evalString(args.getOrNull(0) ?: "\"words phonemes\"")
                val pointSpec = evalString(args.getOrNull(1) ?: "\"\"")
                val pointNames = pointSpec.split(" ").filter { it.isNotBlank() }.toSet()
                val tiers = tierSpec.split(" ").filter { it.isNotBlank() }.map { tName ->
                    if (tName in pointNames) PointTier(tName, emptyList())
                    else IntervalTier(tName, listOf(TextInterval(0.0, activeSound.durationSec, "")))
                }
                val tg = TextGridObject(nextId(), activeSound.name, 0.0, activeSound.durationSec, tiers)
                addObject(tg)
                selectedIds.clear()
                selectedIds.add(tg.id)
                logOut("Created TextGrid ${tg.name} (${tg.id})")
            }
            cmdName.equals("Voice report", ignoreCase = true) && activeSound != null -> {
                logOut(NativePraatBridge.computeVoiceReport(activeSound))
            }
            else -> logOut("Executed: $line")
        }
    }

    private fun evalCommandNumber(expr: String): Double {
        val colonIdx = expr.indexOf(':')
        val cmd = (if (colonIdx >= 0) expr.substring(0, colonIdx) else expr).trim()
        val args = if (colonIdx >= 0) splitArgs(expr.substring(colonIdx + 1)) else emptyList()
        val selected = getObjects().firstOrNull { it.id in selectedIds }

        return when {
            cmd.startsWith("Get mean") && selected is PitchObject -> {
                val tStart = evalNumber(args.getOrNull(0) ?: "0")
                val tEnd = evalNumber(args.getOrNull(1) ?: "0")
                val vals = selected.f0.indices.mapNotNull { idx ->
                    val t = selected.t1 + idx * selected.dt
                    val f = selected.f0[idx]
                    if (f > 0f && (tEnd <= tStart || (t >= tStart && t <= tEnd))) f.toDouble() else null
                }
                if (vals.isEmpty()) 0.0 else vals.average()
            }
            cmd.startsWith("Get mean") && selected is FormantObject -> {
                val fNum = evalNumber(args.getOrNull(0) ?: "1").toInt().coerceIn(1, 5) - 1
                val tStart = evalNumber(args.getOrNull(1) ?: "0")
                val tEnd = evalNumber(args.getOrNull(2) ?: "0")
                val vals = selected.frames.mapNotNull { fr ->
                    if ((tEnd <= tStart || (fr.time >= tStart && fr.time <= tEnd)) && fNum < fr.nFormants) {
                        fr.frequencies[fNum].toDouble()
                    } else null
                }
                if (vals.isEmpty()) 0.0 else vals.average()
            }
            cmd.startsWith("Get mean") && selected is IntensityObject -> {
                selected.meanDb
            }
            cmd.startsWith("Get number of intervals") && selected is TextGridObject -> {
                val tierIdx = evalNumber(args.getOrNull(0) ?: "1").toInt() - 1
                val tier = selected.tiers.getOrNull(tierIdx) as? IntervalTier
                tier?.intervals?.size?.toDouble() ?: 0.0
            }
            cmd.startsWith("Get total duration") && selected is SoundObject -> selected.durationSec
            else -> 0.0
        }
    }

    private fun evalStringArgs(raw: String): String {
        return splitArgs(raw).joinToString("") { evalString(it) }
    }

    private fun splitArgs(raw: String): List<String> {
        val result = ArrayList<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var parenDepth = 0
        for (ch in raw) {
            when {
                ch == '"' -> {
                    inQuotes = !inQuotes
                    cur.append(ch)
                }
                !inQuotes && ch == '(' -> {
                    parenDepth++
                    cur.append(ch)
                }
                !inQuotes && ch == ')' -> {
                    parenDepth--
                    cur.append(ch)
                }
                !inQuotes && parenDepth == 0 && ch == ',' -> {
                    result.add(cur.toString().trim())
                    cur.clear()
                }
                else -> cur.append(ch)
            }
        }
        if (cur.isNotEmpty()) result.add(cur.toString().trim())
        return result
    }

    private fun evalString(expr: String): String {
        val trimmed = expr.trim()
        if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length >= 2) {
            var inner = trimmed.substring(1, trimmed.length - 1)
            Regex("'([A-Za-z_][A-Za-z0-9_]*\\$?)'").findAll(inner).toList().reversed().forEach { m ->
                val key = m.groupValues[1]
                val rep = if (key.endsWith("$")) strVars[key.dropLast(1)] ?: ""
                else numVars[key]?.let { if (it == it.toLong().toDouble()) it.toLong().toString() else String.format("%.3f", it) } ?: ""
                inner = inner.replaceRange(m.range, rep)
            }
            return inner
        }
        if (trimmed.startsWith("fixed$(")) {
            val inner = trimmed.removePrefix("fixed$(").removeSuffix(")")
            val parts = splitArgs(inner)
            val v = evalNumber(parts.getOrNull(0) ?: "0")
            val dec = evalNumber(parts.getOrNull(1) ?: "2").toInt().coerceIn(0, 8)
            return String.format("%.${dec}f", v)
        }
        if (trimmed.endsWith("$")) {
            return strVars[trimmed.dropLast(1)] ?: ""
        }
        if (trimmed in numVars) {
            val v = numVars[trimmed] ?: 0.0
            return if (v == v.toLong().toDouble()) v.toLong().toString() else String.format("%.3f", v)
        }
        return evalNumber(trimmed).let { v ->
            if (v == v.toLong().toDouble()) v.toLong().toString() else String.format("%.3f", v)
        }
    }

    private fun evalCondition(cond: String): Boolean {
        return when {
            cond.contains(">=") -> {
                val p = cond.split(">=", limit = 2)
                evalNumber(p[0]) >= evalNumber(p[1])
            }
            cond.contains("<=") -> {
                val p = cond.split("<=", limit = 2)
                evalNumber(p[0]) <= evalNumber(p[1])
            }
            cond.contains("<>") -> {
                val p = cond.split("<>", limit = 2)
                evalNumber(p[0]) != evalNumber(p[1])
            }
            cond.contains(">") -> {
                val p = cond.split(">", limit = 2)
                evalNumber(p[0]) > evalNumber(p[1])
            }
            cond.contains("<") -> {
                val p = cond.split("<", limit = 2)
                evalNumber(p[0]) < evalNumber(p[1])
            }
            cond.contains("=") -> {
                val p = cond.split("=", limit = 2)
                evalNumber(p[0]) == evalNumber(p[1])
            }
            else -> evalNumber(cond) != 0.0
        }
    }

    private fun evalNumber(expr: String): Double {
        val clean = expr.trim()
        clean.toDoubleOrNull()?.let { return it }
        numVars[clean]?.let { return it }

        // Simple recursive arithmetic parser
        var pos = 0
        fun skipWs() { while (pos < clean.length && clean[pos].isWhitespace()) pos++ }
        fun parseExpr(): Double {
            fun parseTerm(): Double {
                fun parseFactor(): Double {
                    skipWs()
                    if (pos >= clean.length) return 0.0
                    if (clean[pos] == '(') {
                        pos++
                        val v = parseExpr()
                        skipWs()
                        if (pos < clean.length && clean[pos] == ')') pos++
                        return v
                    }
                    if (clean[pos] == '-') {
                        pos++
                        return -parseFactor()
                    }
                    val start = pos
                    while (pos < clean.length && (clean[pos].isLetterOrDigit() || clean[pos] == '.' || clean[pos] == '_')) pos++
                    val tok = clean.substring(start, pos)
                    return tok.toDoubleOrNull() ?: numVars[tok] ?: 0.0
                }
                var lhs = parseFactor()
                while (true) {
                    skipWs()
                    if (pos < clean.length && clean[pos] == '*') { pos++; lhs *= parseFactor() }
                    else if (pos < clean.length && clean[pos] == '/') {
                        pos++
                        val r = parseFactor()
                        lhs = if (abs(r) > 1e-12) lhs / r else 0.0
                    } else break
                }
                return lhs
            }
            var lhs = parseTerm()
            while (true) {
                skipWs()
                if (pos < clean.length && clean[pos] == '+') { pos++; lhs += parseTerm() }
                else if (pos < clean.length && clean[pos] == '-') { pos++; lhs -= parseTerm() }
                else break
            }
            return lhs
        }
        return parseExpr()
    }
}
