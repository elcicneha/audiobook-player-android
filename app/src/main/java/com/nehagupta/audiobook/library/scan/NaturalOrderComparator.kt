package com.nehagupta.audiobook.library.scan

/**
 * Compares strings by splitting them into runs of digits and non-digits, comparing
 * numeric runs by parsed Long value and non-numeric runs case-insensitively. This
 * yields the human-natural ordering "Ch01" < "Ch02" < "Ch10" expected by LIB-05
 * when track tags are absent.
 */
object NaturalOrderComparator : Comparator<String> {

    override fun compare(a: String, b: String): Int {
        val aRuns = split(a)
        val bRuns = split(b)
        val limit = minOf(aRuns.size, bRuns.size)
        var i = 0
        while (i < limit) {
            val ra = aRuns[i]
            val rb = bRuns[i]
            val aNumeric = ra.first().isDigit()
            val bNumeric = rb.first().isDigit()
            val cmp = when {
                aNumeric && bNumeric -> {
                    val av = ra.toLongOrNull() ?: Long.MAX_VALUE
                    val bv = rb.toLongOrNull() ?: Long.MAX_VALUE
                    val byValue = av.compareTo(bv)
                    if (byValue != 0) byValue else ra.compareTo(rb)
                }
                aNumeric && !bNumeric -> -1
                !aNumeric && bNumeric -> 1
                else -> ra.compareTo(rb, ignoreCase = true)
            }
            if (cmp != 0) return cmp
            i++
        }
        return aRuns.size.compareTo(bRuns.size)
    }

    private fun split(s: String): List<String> {
        if (s.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        var start = 0
        var inDigits = s[0].isDigit()
        for (idx in 1 until s.length) {
            val d = s[idx].isDigit()
            if (d != inDigits) {
                out.add(s.substring(start, idx))
                start = idx
                inDigits = d
            }
        }
        out.add(s.substring(start))
        return out
    }
}
