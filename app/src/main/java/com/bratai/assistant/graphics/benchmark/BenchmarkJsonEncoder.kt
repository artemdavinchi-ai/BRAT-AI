package com.bratai.assistant.graphics.benchmark

object BenchmarkJsonEncoder {
    fun encode(result: BenchmarkRunResult): String = buildString {
        append("{\n")
        field("schemaVersion", result.schemaVersion.toString(), false)
        field("scenarioId", quote(result.scenarioId), false)
        field("startedAtEpochMillis", result.startedAtEpochMillis.toString(), false)
        field("instrumentation", quote(result.instrumentation), false)
        append("  \"config\": {\n")
        append("    \"warmupMillis\": ${result.config.warmupMillis},\n")
        append("    \"measurementMillis\": ${result.config.measurementMillis},\n")
        append("    \"repetitions\": ${result.config.repetitions},\n")
        append("    \"maxSamplesPerRepetition\": ${result.config.maxSamplesPerRepetition}\n")
        append("  },\n")
        append("  \"repetitions\": [\n")
        result.repetitions.forEachIndexed { index, repetition ->
            append("    {\n")
            append("      \"index\": ${repetition.index},\n")
            append("      \"elapsedNanos\": ${repetition.elapsedNanos},\n")
            append("      \"statistics\": {\n")
            val s = repetition.statistics
            append("        \"sampleCount\": ${s.sampleCount},\n")
            append("        \"minNanos\": ${s.minNanos},\n")
            append("        \"medianNanos\": ${s.medianNanos},\n")
            append("        \"p90Nanos\": ${s.p90Nanos},\n")
            append("        \"p95Nanos\": ${s.p95Nanos},\n")
            append("        \"p99Nanos\": ${s.p99Nanos},\n")
            append("        \"maxNanos\": ${s.maxNanos},\n")
            append("        \"meanNanos\": ${s.meanNanos}\n")
            append("      },\n")
            append("      \"samplesNanos\": [")
            repetition.samplesNanos.forEachIndexed { sampleIndex, sample ->
                if (sampleIndex > 0) append(",")
                if (sampleIndex % 16 == 0) append("\n        ")
                append(sample)
            }
            append("\n      ]\n")
            append("    }")
            append(if (index == result.repetitions.lastIndex) "\n" else ",\n")
        }
        append("  ],\n")
        append("  \"notes\": [")
        result.notes.forEachIndexed { index, note ->
            if (index > 0) append(",")
            append(quote(note))
        }
        append("]\n")
        append("}\n")
    }

    private fun StringBuilder.field(name: String, value: String, last: Boolean) {
        append("  ").append(quote(name)).append(": ").append(value)
            .append(if (last) "\n" else ",\n")
    }

    private fun quote(value: String): String = buildString {
        append('"')
        value.forEach { char ->
            when (char) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
            }
        }
        append('"')
    }
}
