// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 かくりつ（確率P） (WingRDP upstream portions)
// Adapted from KAKURITU-P/WingRDP input-pad at f2656aa0c01b873eceffe755f3270c03134f9019.
package dev.swingrdp.integration

/** 修飾キーの押下状態（sticky: タップで固定、通常キー押下で解除） */
data class Mods(
    var ctrl: Boolean = false,
    var shift: Boolean = false,
    var alt: Boolean = false,
    var win: Boolean = false,
) {
    fun any() = ctrl || shift || alt || win
    fun clear() { ctrl = false; shift = false; alt = false; win = false }
}

data class KeyDef(
    val label: String,
    val scancode: Int,
    val weight: Float = 1f,
    val isModifier: Boolean = false,
    val isFnToggle: Boolean = false,
    val isSymbolToggle: Boolean = false,
    /** 長押しで入力される記号（左上に副ラベル表示） */
    val symLabel: String? = null,
    val symSc: Int = 0,
    val symShift: Boolean = false,
    /** 記号レイヤーでタップ時に Shift を押して送信する */
    val tapShift: Boolean = false,
    /** 物理スキャンコードがないキーを Unicode 入力イベントで送る */
    val unicodeCodePoint: Int? = null,
    /** Auto-repeat is suppressed for IME/layout toggles. */
    val noRepeat: Boolean = false,
)

/**
 * JIS / US 配列（Windows Set-1 スキャンコード）。
 * 配列選択は Display の詳細設定で JIS / US / 端末設定に従う から選べる。
 * 既定（端末設定に従う）では日本語ロケールでJIS、それ以外でUSを使う。
 * 日本語変換はリモート側のIMEが担い、Fnレイヤーでファンクション/編集キーを提供する。
 */
object KeyLayout {

    /**
     * キーに印字された文字。文字キーでなければ null。
     * RDP 先の Windows はスキャンコードで正しく受け取れるが、Android 操作では配列の解釈が違うため、
     * この文字を使って送る。英字は Shift の状態で大文字・小文字を決める（記号はラベルのまま）。
     */
    fun printedChar(label: String, shift: Boolean): Char? {
        if (label == "Space") return ' '
        // JIS 配列の上段の長いマイナスキー
        if (label == "ー") return '-'
        if (label.length != 1) return null
        val c = label[0]
        return when {
            c in 'a'..'z' -> if (shift) c.uppercaseChar() else c
            c in 'A'..'Z' -> if (shift) c else c.lowercaseChar()
            else -> c
        }
    }

    val EXT_KEYS = setOf(
        0x47, 0x48, 0x49, 0x4B, 0x4D, 0x4F, 0x50, 0x51, 0x52, 0x53,
        0x5B, 0x5C, 0x5D,
    )

    // spacer（scancode < 0）は描画・入力なしの余白
    val rowToolbar = listOf(
        KeyDef("半/全", 0x29, 1.25f, noRepeat = true),
        KeyDef("Esc", 0x01, 1.0f),
        KeyDef("Tab", 0x0F, 1.0f),
        KeyDef(",", 0x33, 0.75f),
        KeyDef(".", 0x34, 0.75f),
        KeyDef("ー", 0x0C, 0.75f),
        KeyDef("?123", 0, 0.95f, isSymbolToggle = true),
        KeyDef("Fn", 0, 1.0f, isFnToggle = true),
    )

    val rowNumber = listOf(
        KeyDef("1", 0x02), KeyDef("2", 0x03), KeyDef("3", 0x04),
        KeyDef("4", 0x05), KeyDef("5", 0x06), KeyDef("6", 0x07),
        KeyDef("7", 0x08), KeyDef("8", 0x09), KeyDef("9", 0x0A),
        KeyDef("0", 0x0B),
    )

    val rowQ = listOf(
        KeyDef("Q", 0x10, symLabel = "%", symSc = 0x06, symShift = true),
        KeyDef("W", 0x11, symLabel = "￥", symSc = 0x7D),
        KeyDef("E", 0x12, symLabel = "|", symSc = 0x7D, symShift = true),
        KeyDef("R", 0x13, symLabel = "^", symSc = 0x0D),
        KeyDef("T", 0x14, symLabel = "[", symSc = 0x1B),
        KeyDef("Y", 0x15, symLabel = "]", symSc = 0x2B),
        KeyDef("U", 0x16, symLabel = "<", symSc = 0x33, symShift = true),
        KeyDef("I", 0x17, symLabel = ">", symSc = 0x34, symShift = true),
        KeyDef("O", 0x18, symLabel = "{", symSc = 0x1B, symShift = true),
        KeyDef("P", 0x19, symLabel = "}", symSc = 0x2B, symShift = true),
    )

    val rowA = listOf(
        KeyDef("", -1, 0.5f),
        KeyDef("A", 0x1E, symLabel = "@", symSc = 0x1A),
        KeyDef("S", 0x1F, symLabel = "#", symSc = 0x04, symShift = true),
        KeyDef("D", 0x20, symLabel = "$", symSc = 0x05, symShift = true),
        KeyDef("F", 0x21, symLabel = "_", symSc = 0x73, symShift = true),
        KeyDef("G", 0x22, symLabel = "&", symSc = 0x07, symShift = true),
        KeyDef("H", 0x23, symLabel = "-", symSc = 0x0C),
        KeyDef("J", 0x24, symLabel = "(", symSc = 0x09, symShift = true),
        KeyDef("K", 0x25, symLabel = ")", symSc = 0x0A, symShift = true),
        KeyDef("L", 0x26, symLabel = "~", symSc = 0x0D, symShift = true),
        KeyDef("", -1, 0.5f),
    )

    val rowZ = listOf(
        KeyDef("Shift", 0x2A, 1.5f, isModifier = true),
        KeyDef("Z", 0x2C),
        KeyDef("X", 0x2D, symLabel = "\"", symSc = 0x03, symShift = true),
        KeyDef("C", 0x2E, symLabel = "'", symSc = 0x08, symShift = true),
        KeyDef("V", 0x2F, symLabel = ":", symSc = 0x34),
        KeyDef("B", 0x30, symLabel = ";", symSc = 0x33),
        KeyDef("N", 0x31, symLabel = "!", symSc = 0x02, symShift = true),
        KeyDef("M", 0x32, symLabel = "?", symSc = 0x35, symShift = true),
        KeyDef("BS", 0x0E, 1.5f),
    )

    val rowBottom = listOf(
        KeyDef("Ctrl", 0x1D, 0.95f, isModifier = true),
        KeyDef("Alt", 0x38, 0.9f, isModifier = true),
        KeyDef("Win", 0x5B, 0.9f, isModifier = true),
        KeyDef("Space", 0x39, 4.3f),
        KeyDef("Enter", 0x1C, 1.2f),
    )

    // English locales use a standard US ANSI mapping. Smaller punctuation weights
    // keep the full physical key set usable on the lower touch display.
    private val rowToolbarUs = listOf(
        KeyDef("", -1, 2.2f),
        KeyDef("Esc", 0x01),
        KeyDef("Tab", 0x0F),
        KeyDef("", -1, 0.8f),
        KeyDef("?123", 0, 1.1f, isSymbolToggle = true),
        KeyDef("Fn", 0, isFnToggle = true),
        KeyDef("", -1, 2.2f),
    )

    private val rowNumberUs = listOf(
        KeyDef("`", 0x29, 0.75f, symLabel = "~", symSc = 0x29, symShift = true),
        KeyDef("1", 0x02, 0.85f, symLabel = "!", symSc = 0x02, symShift = true),
        KeyDef("2", 0x03, 0.85f, symLabel = "@", symSc = 0x03, symShift = true),
        KeyDef("3", 0x04, 0.85f, symLabel = "#", symSc = 0x04, symShift = true),
        KeyDef("4", 0x05, 0.85f, symLabel = "$", symSc = 0x05, symShift = true),
        KeyDef("5", 0x06, 0.85f, symLabel = "%", symSc = 0x06, symShift = true),
        KeyDef("6", 0x07, 0.85f, symLabel = "^", symSc = 0x07, symShift = true),
        KeyDef("7", 0x08, 0.85f, symLabel = "&", symSc = 0x08, symShift = true),
        KeyDef("8", 0x09, 0.85f, symLabel = "*", symSc = 0x09, symShift = true),
        KeyDef("9", 0x0A, 0.85f, symLabel = "(", symSc = 0x0A, symShift = true),
        KeyDef("0", 0x0B, 0.85f, symLabel = ")", symSc = 0x0B, symShift = true),
        KeyDef("-", 0x0C, 0.95f, symLabel = "_", symSc = 0x0C, symShift = true),
        KeyDef("=", 0x0D, 0.95f, symLabel = "+", symSc = 0x0D, symShift = true),
    )

    private val rowQUs = listOf(
        KeyDef("Q", 0x10, 0.95f), KeyDef("W", 0x11, 0.95f),
        KeyDef("E", 0x12, 0.95f), KeyDef("R", 0x13, 0.95f),
        KeyDef("T", 0x14, 0.95f), KeyDef("Y", 0x15, 0.95f),
        KeyDef("U", 0x16, 0.95f), KeyDef("I", 0x17, 0.95f),
        // JIS の O/P ヒント ({/}) を外し、US の [ ] \ に正しいシフト記号を割り当てる
        KeyDef("O", 0x18, 0.95f), KeyDef("P", 0x19, 0.95f),
        KeyDef("[", 0x1A, 0.8f, symLabel = "{", symSc = 0x1A, symShift = true),
        KeyDef("]", 0x1B, 0.8f, symLabel = "}", symSc = 0x1B, symShift = true),
        KeyDef("\\", 0x2B, 0.8f, symLabel = "|", symSc = 0x2B, symShift = true),
    )

    private val rowAUs = listOf(
        KeyDef("", -1, 0.4f),
        KeyDef("A", 0x1E, 0.9f), KeyDef("S", 0x1F, 0.9f),
        KeyDef("D", 0x20, 0.9f), KeyDef("F", 0x21, 0.9f),
        KeyDef("G", 0x22, 0.9f), KeyDef("H", 0x23, 0.9f),
        KeyDef("J", 0x24, 0.9f), KeyDef("K", 0x25, 0.9f),
        KeyDef("L", 0x26, 0.9f),
        KeyDef(";", 0x27, 0.85f, symLabel = ":", symSc = 0x27, symShift = true),
        KeyDef("'", 0x28, 0.85f, symLabel = "\"", symSc = 0x28, symShift = true),
        KeyDef("", -1, 0.4f),
    )

    private val rowZUs = listOf(
        KeyDef("Shift", 0x2A, 1.1f, isModifier = true),
        KeyDef("Z", 0x2C, 0.9f), KeyDef("X", 0x2D, 0.9f),
        KeyDef("C", 0x2E, 0.9f), KeyDef("V", 0x2F, 0.9f),
        KeyDef("B", 0x30, 0.9f), KeyDef("N", 0x31, 0.9f), KeyDef("M", 0x32, 0.9f),
        KeyDef(",", 0x33, 0.75f, symLabel = "<", symSc = 0x33, symShift = true),
        KeyDef(".", 0x34, 0.75f, symLabel = ">", symSc = 0x34, symShift = true),
        KeyDef("/", 0x35, 0.75f, symLabel = "?", symSc = 0x35, symShift = true),
        KeyDef("BS", 0x0E, 1.1f),
    )

    private val symbolToolbar = rowToolbar.map { key ->
        if (key.isSymbolToggle) key.copy(label = "ABC") else key
    }
    private val symbolToolbarUs = rowToolbarUs.map { key ->
        if (key.isSymbolToggle) key.copy(label = "ABC") else key
    }

    private fun symbol(label: String, scancode: Int, shift: Boolean = false) =
        KeyDef(label, scancode, tapShift = shift)
    private fun unicode(label: String, codePoint: Int) =
        KeyDef(label, -1, unicodeCodePoint = codePoint)

    private val symbolRowQ = listOf(
        symbol("%", 0x06, true), symbol("￥", 0x7D), symbol("|", 0x7D, true),
        symbol("^", 0x0D), symbol("[", 0x1B), symbol("]", 0x2B),
        symbol("<", 0x33, true), symbol(">", 0x34, true),
        symbol("{", 0x1B, true), symbol("}", 0x2B, true),
    )

    private val symbolRowA = listOf(
        KeyDef("", -1, 0.5f), symbol("@", 0x1A), symbol("#", 0x04, true),
        symbol("$", 0x05, true), symbol("_", 0x73, true), symbol("&", 0x07, true),
        unicode("=", '='.code), symbol("(", 0x09, true), symbol(")", 0x0A, true),
        symbol("~", 0x0D, true),
        KeyDef("", -1, 0.5f),
    )

    private val symbolRowZ = listOf(
        symbol("\"", 0x03, true), symbol("'", 0x08, true),
        symbol(":", 0x28), symbol(";", 0x27),
        // JIS: ':' / ';' の Shift は '*' / '+'。'!' と '?' は数字・長押しにもあるので置き換える
        symbol("*", 0x28, true), symbol("+", 0x27, true),
        KeyDef("BS", 0x0E, 1.45f),
    )

    private val symbolRowNumberUs = listOf(
        symbol("~", 0x29, true), symbol("!", 0x02, true), symbol("@", 0x03, true),
        symbol("#", 0x04, true), symbol("$", 0x05, true), symbol("%", 0x06, true),
        symbol("^", 0x07, true), symbol("&", 0x08, true), symbol("*", 0x09, true),
        symbol("(", 0x0A, true), symbol(")", 0x0B, true), symbol("_", 0x0C, true),
        symbol("+", 0x0D, true),
    )

    private val symbolRowQUs = listOf(
        symbol("`", 0x29), symbol("[", 0x1A), symbol("]", 0x1B),
        symbol("{", 0x1A, true), symbol("}", 0x1B, true),
        symbol("\\", 0x2B), symbol("|", 0x2B, true),
        symbol("-", 0x0C), symbol("=", 0x0D), symbol(":", 0x27, true),
        symbol(";", 0x27), symbol("\"", 0x28, true), symbol("'", 0x28),
    )

    private val symbolRowAUs = listOf(
        KeyDef("", -1, 0.4f), symbol("@", 0x03, true), symbol("#", 0x04, true),
        symbol("$", 0x05, true), symbol("%", 0x06, true), symbol("&", 0x07, true),
        symbol("*", 0x09, true), symbol("(", 0x0A, true), symbol(")", 0x0B, true),
        symbol("<", 0x33, true), symbol(">", 0x34, true), symbol("?", 0x35, true),
        KeyDef("", -1, 0.4f),
    )

    private val symbolRowZUs = listOf(
        // : と " は Q 行にあるため重複を削除（記号レイヤー内で同じ記号が出ないようにする）
        symbol(",", 0x33), symbol(".", 0x34), symbol("/", 0x35),
        symbol("<", 0x33, true), symbol(">", 0x34, true), symbol("?", 0x35, true),
        KeyDef("BS", 0x0E, 1.45f),
    )

    // Fn レイヤーの配列/編集キー。文字行と最下段の入力も継続して使える。
    private val fnRowNumber = listOf(
        KeyDef("F1", 0x3B), KeyDef("F2", 0x3C), KeyDef("F3", 0x3D),
        KeyDef("F4", 0x3E), KeyDef("F5", 0x3F), KeyDef("F6", 0x40),
        KeyDef("F7", 0x41), KeyDef("F8", 0x42), KeyDef("F9", 0x43),
        KeyDef("F10", 0x44),
    )

    private val fnRowQ = listOf(
        KeyDef("F11", 0x57), KeyDef("F12", 0x58),
        KeyDef("←", 0x4B), KeyDef("↑", 0x48), KeyDef("↓", 0x50), KeyDef("→", 0x4D),
        KeyDef("Home", 0x47), KeyDef("End", 0x4F), KeyDef("PgUp", 0x49),
        KeyDef("PgDn", 0x51), KeyDef("Del", 0x53),
    )

    private val fnRowA = listOf(
        KeyDef("", -1, 0.5f), KeyDef("Ins", 0x52), KeyDef("Caps", 0x3A),
        KeyDef("", -1, 1f), KeyDef("", -1, 1f), KeyDef("", -1, 1f),
        KeyDef("", -1, 1f), KeyDef("", -1, 1f), KeyDef("", -1, 1f),
    )

    private val fnRowZ = listOf(
        KeyDef("Shift", 0x2A, 1.45f, isModifier = true),
        KeyDef("Z", 0x2C), KeyDef("X", 0x2D), KeyDef("C", 0x2E),
        KeyDef("V", 0x2F), KeyDef("B", 0x30), KeyDef("N", 0x31),
        KeyDef("M", 0x32), KeyDef(",", 0x33), KeyDef(".", 0x34),
        KeyDef("-", 0x0C), KeyDef("BS", 0x0E, 1.45f),
    )

    fun rows(fnMode: Boolean, symbolMode: Boolean, japaneseLayout: Boolean): List<List<KeyDef>> {
        val toolbar = if (japaneseLayout) rowToolbar else rowToolbarUs
        return when {
            fnMode -> listOf(toolbar, fnRowNumber, fnRowQ, fnRowA, fnRowZ, rowBottom)
            symbolMode -> if (japaneseLayout)
                listOf(symbolToolbar, rowNumber, symbolRowQ, symbolRowA, symbolRowZ, rowBottom)
            else
                listOf(symbolToolbarUs, symbolRowNumberUs, symbolRowQUs, symbolRowAUs, symbolRowZUs, rowBottom)
            else -> if (japaneseLayout)
                listOf(rowToolbar, rowNumber, rowQ, rowA, rowZ, rowBottom)
            else
                listOf(rowToolbarUs, rowNumberUs, rowQUs, rowAUs, rowZUs, rowBottom)
        }
    }
}
