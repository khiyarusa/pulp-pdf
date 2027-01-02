package dev.pumpkinlabs.pulp.feature.reader

/**
 * Compares two names in natural order so `page-2.png` sorts before `page-10.png`.
 * Digit runs compare numerically (ignoring leading zeros); other characters compare
 * case-insensitively.
 */
internal fun compareNatural(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var endA = i
            while (endA < a.length && a[endA].isDigit()) endA++
            var endB = j
            while (endB < b.length && b[endB].isDigit()) endB++
            val numberA = a.substring(i, endA).trimStart('0')
            val numberB = b.substring(j, endB).trimStart('0')
            val compared = if (numberA.length != numberB.length) {
                numberA.length.compareTo(numberB.length)
            } else {
                numberA.compareTo(numberB)
            }
            if (compared != 0) return compared
            i = endA
            j = endB
        } else {
            val compared = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (compared != 0) return compared
            i++
            j++
        }
    }
    return (a.length - i).compareTo(b.length - j)
}
