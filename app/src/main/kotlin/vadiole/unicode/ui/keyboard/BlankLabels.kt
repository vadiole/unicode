package vadiole.unicode.ui.keyboard

import java.util.Collections
import vadiole.unicode.data.CodePoint

// Abbreviations from NameAliases.txt, and the code charts' dashed-box labels for spaces that have none
// https://www.unicode.org/Public/UCD/latest/ucd/NameAliases.txt
private val BLANKS = intArrayOf(
    0x0020, 0x00A0, 0x00AD, 0x034F, 0x061C, 0x180B, 0x180C, 0x180D, 0x180E, 0x180F,
    0x2000, 0x2001, 0x2002, 0x2003, 0x2004, 0x2005, 0x2006, 0x2007, 0x2008, 0x2009, 0x200A,
    0x200B, 0x200C, 0x200D, 0x200E, 0x200F, 0x2028, 0x2029, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x202F,
    0x205F, 0x2060, 0x2066, 0x2067, 0x2068, 0x2069, 0x3000, 0xFEFF,
)
private val BLANK_LABELS = arrayOf(
    "SP", "NBSP", "SHY", "CGJ", "ALM", "FVS1", "FVS2", "FVS3", "MVS", "FVS4",
    "NQSP", "MQSP", "ENSP", "EMSP", "3/MSP", "4/MSP", "6/MSP", "FSP", "PSP", "THSP", "HSP",
    "ZWSP", "ZWNJ", "ZWJ", "LRM", "RLM", "LSEP", "PSEP", "LRE", "RLE", "PDF", "LRO", "RLO", "NNBSP",
    "MMSP", "WJ", "LRI", "RLI", "FSI", "PDI", "IDSP", "BOM",
)
private const val VS_FIRST = 0xFE00
private const val VS_COUNT = 16
private const val VS_SUPPLEMENT_FIRST = 0xE0100
private const val VS_SUPPLEMENT_COUNT = 240

private fun withBlankLabels(abbreviations: Map<CodePoint, String>): Map<CodePoint, String> {
    val labels = HashMap<CodePoint, String>(abbreviations.size + BLANKS.size + VS_COUNT + VS_SUPPLEMENT_COUNT)
    for (index in BLANKS.indices) labels[CodePoint(BLANKS[index])] = BLANK_LABELS[index]
    for (index in 0 until VS_COUNT) labels[CodePoint(VS_FIRST + index)] = "VS${index + 1}"
    for (index in 0 until VS_SUPPLEMENT_COUNT) labels[CodePoint(VS_SUPPLEMENT_FIRST + index)] = "VS${index + VS_COUNT + 1}"
    labels.putAll(abbreviations)
    return labels
}

class BlankLabelCache {
    private var source: Map<CodePoint, String>? = null
    private var labels: Map<CodePoint, String> = Collections.emptyMap()

    fun of(abbreviations: Map<CodePoint, String>): Map<CodePoint, String> {
        if (abbreviations !== source) {
            source = abbreviations
            labels = withBlankLabels(abbreviations)
        }
        return labels
    }
}
