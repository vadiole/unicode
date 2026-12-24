package vadiole.unicode.data

fun <T> Array<T>.binarySearch(fromIndex: Int = 0, toIndex: Int = size, comparison: (T) -> Int): Int {
    var low = fromIndex
    var high = toIndex - 1

    while (low <= high) {
        val mid = (low + high).ushr(1) // safe from overflows
        val midVal = get(mid)
        val cmp = comparison(midVal)

        if (cmp < 0)
            low = mid + 1
        else if (cmp > 0)
            high = mid - 1
        else
            return mid // key found
    }
    return -(low + 1)  // key not found
}

fun IntArray.lowerBound(value: Int, fromIndex: Int = 0, toIndex: Int = size): Int =
    java.util.Arrays.binarySearch(this, fromIndex, toIndex, value).let { if (it < 0) -it - 1 else it }
