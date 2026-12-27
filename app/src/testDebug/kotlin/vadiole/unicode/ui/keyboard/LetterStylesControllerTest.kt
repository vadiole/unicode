package vadiole.unicode.ui.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vadiole.unicode.ui.keyboard.LetterStylesController.Shift

class LetterStylesControllerTest {

    private class Editor : LetterStylesController.Output {
        val text = StringBuilder()
        var selStart = 0
        var selEnd = 0
        var compStart = -1
        var compEnd = -1
        var composes = true
        var maxLength = Int.MAX_VALUE
        var alive = true
        var caps = false
        var capsFlags = LetterStylesController.CAPS_SENTENCES
        var capsQueries = 0
        var time = 1_000L
        var finishes = 0
        var enters = 0
        var deletes = 0
        val calls = ArrayList<String>()
        val updates = ArrayDeque<IntArray>()
        private var batch = 0
        private var isDirty = false
        private var reported = intArrayOf(0, 0, -1, -1)

        fun reset(initial: String, start: Int, end: Int = start) {
            text.setLength(0)
            text.append(initial)
            selStart = start
            selEnd = end
            compStart = -1
            compEnd = -1
            reported = intArrayOf(start, end, -1, -1)
            updates.clear()
            calls.clear()
        }

        override fun compose(text: String): Boolean {
            if (!alive) return false
            calls += "compose:$text"
            if (!composes) {
                replace(selStart, selEnd, text)
            } else {
                val start = if (compStart >= 0) compStart else selStart
                val end = if (compStart >= 0) compEnd else selEnd
                val inserted = replace(start, end, text)
                if (inserted.isEmpty()) {
                    compStart = -1
                    compEnd = -1
                } else {
                    compStart = start
                    compEnd = start + inserted.length
                }
            }
            changed()
            return true
        }

        override fun finish() {
            calls += "finish"
            finishes++
            compStart = -1
            compEnd = -1
            changed()
        }

        override fun commit(text: String): Boolean {
            if (!alive) return false
            calls += "commit:$text"
            insertCommitted(text)
            return true
        }

        override fun restyle(map: IntArray, reversed: Boolean): Boolean {
            val start = minOf(selStart, selEnd)
            val end = maxOf(selStart, selEnd)
            val styled = LetterStyles.restyle(text.substring(start, end), map, reversed) ?: return false
            calls += "restyle:$styled"
            text.replace(start, end, styled)
            selStart = start
            selEnd = start + styled.length
            changed()
            return true
        }

        override fun deleteBefore() {
            calls += "delete"
            deletes++
            if (selStart != selEnd) {
                replace(selStart, selEnd, "")
            } else if (selStart > 0) {
                replace(selStart - Character.charCount(Character.codePointBefore(text, selStart)), selStart, "")
            }
            changed()
        }

        override fun enter() {
            calls += "enter"
            enters++
            insertCommitted("\n")
        }

        override fun capsFlags() = capsFlags

        override fun capsMode(): Boolean {
            capsQueries++
            return caps
        }

        override fun beginBatch() {
            calls += "begin"
            batch++
        }

        override fun endBatch() {
            calls += "end"
            batch--
            if (batch == 0 && isDirty) {
                isDirty = false
                report()
            }
        }

        override fun now() = time

        fun tap(position: Int, keepsComposing: Boolean = true) {
            selStart = position
            selEnd = position
            if (!keepsComposing) {
                compStart = -1
                compEnd = -1
            }
            changed()
        }

        private fun insertCommitted(text: String) {
            val start = if (compStart >= 0) compStart else selStart
            val end = if (compStart >= 0) compEnd else selEnd
            replace(start, end, text)
            compStart = -1
            compEnd = -1
            changed()
        }

        private fun replace(start: Int, end: Int, replacement: String): String {
            val room = maxLength - (text.length - (end - start))
            val inserted = if (replacement.length > room) replacement.substring(0, maxOf(0, room)) else replacement
            text.replace(start, end, inserted)
            selStart = start + inserted.length
            selEnd = selStart
            return inserted
        }

        private fun changed() {
            if (batch > 0) isDirty = true else report()
        }

        private fun report() {
            val update = intArrayOf(selStart, selEnd, compStart, compEnd)
            if (update.contentEquals(reported)) return
            reported = update
            updates.addLast(update)
        }
    }

    private val output = Editor()
    private val controller = LetterStylesController(output, DOUBLE_TAP).apply {
        startSession(0, 0, restarting = false)
        setStyle(LetterStyle.PLAIN, LetterStyle.PLAIN.base)
    }

    private fun session(initial: String, start: Int, end: Int = start) {
        output.reset(initial, start, end)
        controller.startSession(start, end, restarting = false)
    }

    private fun deliverOne() {
        val update = output.updates.removeFirst()
        controller.updateSelection(update[0], update[1], update[2], update[3])
    }

    private fun deliver() {
        while (output.updates.isNotEmpty()) deliverOne()
    }

    private fun type(text: String) {
        for (c in text) if (c == ' ') space() else tap(c)
    }

    private fun space() {
        controller.keyDown(' ')
        controller.space()
    }

    private fun backspace() {
        controller.keyDown(KeyboardLetters.DELETE)
        controller.delete()
    }

    private fun style(style: LetterStyle) = controller.chooseStyle(style, style.base)

    private fun composing() = if (output.compStart < 0) "" else output.text.substring(output.compStart, output.compEnd)

    private fun tapShift(after: Long = 1_000L) {
        output.time += after
        controller.shiftDown()
        controller.shiftUp()
    }

    private fun tap(char: Char) {
        controller.keyDown(char)
        controller.key(char)
    }

    private fun typed() = output.text.toString()

    @Test
    fun choosingAStyleRestylesTheSelection() {
        session("say hello now", 4, 9)
        style(LetterStyle.ITALIC)
        controller.restyleSelection()
        deliver()
        val hello = LetterStyles.render("hello", LetterStyle.ITALIC.base)
        assertEquals("say $hello now", typed())
        assertEquals(4, controller.selectionStart)
        assertEquals(4 + hello.length, controller.selectionEnd)
        style(LetterStyle.MONOSPACE)
        controller.restyleSelection()
        deliver()
        assertEquals("say " + LetterStyles.render("hello", LetterStyle.MONOSPACE.base) + " now", typed())
    }

    @Test
    fun choosingAStyleWithoutASelectionWritesNothing() {
        session("say hello now", 4)
        style(LetterStyle.ITALIC)
        controller.restyleSelection()
        deliver()
        assertEquals("say hello now", typed())
        assertTrue(output.calls.none { it.startsWith("restyle") })
    }

    @Test
    fun tapTogglesShift() {
        tapShift()
        assertEquals(Shift.ONCE, controller.shift)
        tapShift()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun doubleTapFromOffLocks() {
        tapShift()
        tapShift(after = 100)
        assertEquals(Shift.LOCKED, controller.shift)
        tap('a')
        tap('b')
        assertEquals("AB", typed())
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun slowSecondTapDoesNotLock() {
        tapShift()
        tapShift(after = DOUBLE_TAP + 1)
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun twoQuickTapsFromAutomaticCapitalsLock() {
        output.caps = true
        controller.open()
        assertEquals(Shift.ONCE, controller.shift)
        tapShift()
        assertEquals(Shift.OFF, controller.shift)
        tapShift(after = 100)
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun tapAndQuickTapFromLockedGiveOnce() {
        tapShift()
        tapShift(after = 100)
        tapShift(after = DOUBLE_TAP + 1)
        assertEquals(Shift.OFF, controller.shift)
        tapShift(after = 100)
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun quickThirdTapUnlocks() {
        tapShift()
        tapShift(after = 100)
        tapShift(after = 100)
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun shiftLetterQuickShiftDoesNotLock() {
        tapShift()
        output.time += 50
        tap('a')
        tapShift(after = 50)
        assertEquals("A", typed())
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun holdFromOffTypesCapitalsAndReturnsOff() {
        controller.shiftDown()
        tap('n')
        tap('a')
        controller.shiftUp()
        assertEquals("NA", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun holdFromAutomaticOnceTypesCapitalsAndReturnsOff() {
        output.caps = true
        controller.open()
        controller.shiftDown()
        for (c in "nasa") tap(c)
        controller.shiftUp()
        assertEquals("NASA", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun holdFromLockedStaysLocked() {
        tapShift()
        tapShift(after = 100)
        output.time += 1_000
        controller.shiftDown()
        tap('o')
        tap('k')
        controller.shiftUp()
        tap('x')
        assertEquals("OKX", typed())
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun holdWithoutTypingKeepsTheTapResult() {
        controller.shiftDown()
        controller.shiftUp()
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun overlappedChordFromOffTypesACapital() {
        controller.shiftDown()
        controller.keyDown('a')
        controller.shiftUp()
        controller.key('a')
        tap('b')
        assertEquals("Ab", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun overlappedChordFromLockedStaysLocked() {
        tapShift()
        tapShift(after = 100)
        output.time += 1_000
        controller.shiftDown()
        controller.keyDown('a')
        controller.shiftUp()
        controller.key('a')
        assertEquals("A", typed())
        assertEquals(Shift.LOCKED, controller.shift)
    }

    @Test
    fun releasingShiftKeepsTheCaseOfALetterAlreadyDown() {
        tapShift()
        controller.keyDown('a')
        tapShift()
        controller.key('a')
        assertEquals("A", typed())
    }

    @Test
    fun rolledLettersUseUpOnce() {
        tapShift()
        controller.keyDown('h')
        controller.key('h')
        controller.keyDown('e')
        controller.key('e')
        assertEquals("He", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun letterCapturedDuringHoldDoesNotUseUpOnce() {
        controller.shiftDown()
        assertTrue(controller.isShiftHeld)
        tap('a')
        assertEquals(Shift.ONCE, controller.shift)
        tap('b')
        controller.shiftUp()
        tap('c')
        assertEquals("ABc", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun digitsAndPunctuationNeverUseUpOnce() {
        tapShift()
        tap('1')
        tap(',')
        controller.space()
        controller.delete()
        tap('a')
        assertEquals("1,A", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun singleCaseStyleTurnsShiftOff() {
        tapShift()
        tapShift(after = 100)
        controller.setStyle(LetterStyle.SQUARED, LetterStyle.SQUARED.base)
        assertEquals(Shift.OFF, controller.shift)
        assertFalse(controller.showsCapitals)
    }

    @Test
    fun shiftUpInSingleCaseStyleDoesNotRelock() {
        tapShift()
        tapShift(after = 100)
        output.time += 1_000
        controller.shiftDown()
        tap('a')
        style(LetterStyle.SUBSCRIPT)
        controller.shiftUp()
        assertEquals(Shift.OFF, controller.shift)
        assertFalse(controller.isShiftHeld)
        tap('a')
        assertEquals("ₐₐ", typed())
    }

    @Test
    fun accessibilityClickTogglesShift() {
        controller.shiftAccessibilityClick()
        assertEquals(Shift.ONCE, controller.shift)
        assertFalse(controller.isShiftHeld)
        controller.shiftAccessibilityClick()
        assertEquals(Shift.OFF, controller.shift)
        controller.lockShift()
        controller.shiftAccessibilityClick()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun accessibilityClicksNeverCountAsDoubleTap() {
        tapShift()
        output.time += 100
        controller.shiftAccessibilityClick()
        tapShift(after = 100)
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun accessibilityClickOnLetterInOnceTypesCapitalAndTurnsShiftOff() {
        controller.shiftAccessibilityClick()
        controller.keyAccessibility('q')
        controller.keyAccessibility('q')
        assertEquals("Qq", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun automaticCapitalsAfterSpaceAndEnter() {
        type("ok")
        tap('.')
        controller.space()
        assertEquals(Shift.ONCE, controller.shift)
        tap('b')
        assertEquals(Shift.OFF, controller.shift)
        output.caps = true
        controller.enterKey()
        assertEquals(1, output.enters)
        assertEquals(Shift.ONCE, controller.shift)
        output.caps = false
        controller.space()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun capitalsAfterASpaceInTheRunNeverAskTheField() {
        output.caps = true
        type("hi")
        space()
        assertEquals(Shift.OFF, controller.shift)
        type("you?")
        space()
        assertEquals(Shift.ONCE, controller.shift)
        type("e.g")
        tap('.')
        space()
        assertEquals(Shift.OFF, controller.shift)
        assertEquals(0, output.capsQueries)
        controller.enterKey()
        assertEquals(1, output.capsQueries)
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun capitalWordsComeFromTheRun() {
        output.capsFlags = LetterStylesController.CAPS_WORDS
        type("new")
        space()
        assertEquals(Shift.ONCE, controller.shift)
        assertEquals(0, output.capsQueries)
    }

    @Test
    fun fieldsWithoutCapitalsAreNeverAsked() {
        output.capsFlags = 0
        output.caps = true
        controller.open()
        type("ok.")
        space()
        controller.enterKey()
        assertEquals(Shift.OFF, controller.shift)
        assertEquals(0, output.capsQueries)
    }

    @Test
    fun anAutomaticCapitalFallsBackWhenTheCursorLeavesTheSentenceStart() {
        type("Hi")
        space()
        output.time += 500
        space()
        deliver()
        assertEquals(Shift.ONCE, controller.shift)
        output.tap(1)
        deliver()
        assertEquals(Shift.OFF, controller.shift)
        tap('x')
        assertEquals("Hxi. ", typed())
    }

    @Test
    fun backspaceWithAnEmptyRunRechecksCapitals() {
        type("hello")
        output.caps = true
        controller.enterKey()
        assertEquals(Shift.ONCE, controller.shift)
        output.caps = false
        backspace()
        assertEquals(Shift.OFF, controller.shift)
        tap('w')
        assertEquals("hellow", typed())
        controller.enterKey()
        deliver()
        output.caps = true
        backspace()
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun aHeldBackspaceRechecksCapitalsOnceOnRelease() {
        session("Hi. Hello", 9)
        controller.open()
        val queries = output.capsQueries
        controller.keyDown(KeyboardLetters.DELETE)
        controller.delete()
        assertEquals(queries + 1, output.capsQueries)
        repeat(4) { controller.delete(isRepeat = true) }
        assertEquals("Hi. ", typed())
        assertEquals(queries + 1, output.capsQueries)
        assertEquals(Shift.OFF, controller.shift)
        output.caps = true
        controller.deleteEnd()
        assertEquals(queries + 2, output.capsQueries)
        assertEquals(Shift.ONCE, controller.shift)
        controller.deleteEnd()
        assertEquals(queries + 2, output.capsQueries)
    }

    @Test
    fun aCursorMoveWithAnEmptyRunRechecksCapitalsOnlyWhileOpen() {
        session("Hello world", 11)
        output.caps = true
        controller.open()
        assertEquals(Shift.ONCE, controller.shift)
        output.caps = false
        output.tap(3)
        deliver()
        assertEquals(Shift.OFF, controller.shift)
        output.caps = true
        output.tap(0)
        deliver()
        assertEquals(Shift.ONCE, controller.shift)
        controller.close()
        val queries = output.capsQueries
        output.tap(5)
        deliver()
        assertEquals(queries, output.capsQueries)
    }

    @Test
    fun directModeSpacesAnswerCapitalsFromWhatTheKeyboardWrote() {
        output.composes = false
        tap('a')
        deliver()
        type("b c")
        tap('.')
        val queries = output.capsQueries
        space()
        assertEquals(Shift.ONCE, controller.shift)
        tap('d')
        space()
        assertEquals(Shift.OFF, controller.shift)
        assertEquals(queries, output.capsQueries)
        deliver()
        output.tap(1)
        deliver()
        space()
        assertEquals(queries + 1, output.capsQueries)
    }

    @Test
    fun aSpaceAfterAFinishedRunAnswersCapitalsWithoutTheField() {
        type("ok.")
        space()
        style(LetterStyle.BOLD)
        assertEquals("", controller.run.toString())
        tapShift()
        assertEquals(Shift.OFF, controller.shift)
        space()
        assertEquals(Shift.ONCE, controller.shift)
        assertEquals(0, output.capsQueries)
    }

    @Test
    fun aTappedShiftSurvivesTheCapsCheck() {
        type("ab")
        deliver()
        tapShift()
        output.tap(1)
        deliver()
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun backspacingOverTheDoubleSpacePeriodDropsTheAutomaticCapital() {
        type("hi")
        space()
        output.time += 500
        space()
        assertEquals(Shift.ONCE, controller.shift)
        backspace()
        backspace()
        assertEquals(Shift.OFF, controller.shift)
        tap('x')
        assertEquals("hix", typed())
        assertEquals(0, output.capsQueries)
    }

    @Test
    fun fullwidthDoubleSpaceGivesACapital() {
        style(LetterStyle.FULLWIDTH)
        type("ok")
        space()
        output.time += 500
        space()
        assertEquals("ｏｋ．　", typed())
        assertEquals(Shift.ONCE, controller.shift)
        tap('n')
        assertEquals("ｏｋ．　Ｎ", typed())
    }

    @Test
    fun returningFromASingleCaseStyleBringsBackTheAutomaticCapital() {
        output.caps = true
        style(LetterStyle.BOLD)
        controller.open()
        assertEquals(Shift.ONCE, controller.shift)
        style(LetterStyle.SQUARED)
        assertEquals(Shift.OFF, controller.shift)
        style(LetterStyle.SCRIPT)
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun anInputRestartRechecksCapitals() {
        type("hi")
        controller.startSession(0, 0, restarting = true)
        output.reset("", 0)
        output.caps = true
        controller.recheckCaps()
        assertEquals(Shift.ONCE, controller.shift)
        assertEquals("", controller.run.toString())
    }

    @Test
    fun aReopenKeepsATappedShift() {
        tapShift()
        controller.open(keepShift = true)
        assertEquals(Shift.ONCE, controller.shift)
        controller.open()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun newGlyphDataRecomposesTheRun() {
        style(LetterStyle.BOLD)
        type("ab")
        val map = LetterStyle.BOLD.base.copyOf()
        map['b'.code] = 0
        controller.updateStyle(LetterStyle.BOLD, map)
        assertEquals("𝐚b", typed())
        assertEquals("𝐚b", composing())
        val composes = output.calls.count { it.startsWith("compose:") }
        controller.updateStyle(LetterStyle.BOLD, map.copyOf())
        assertEquals(composes, output.calls.count { it.startsWith("compose:") })
        controller.updateStyle(LetterStyle.PLAIN, LetterStyle.PLAIN.base)
        assertEquals("ab", typed())
    }

    @Test
    fun automaticCapitalsKeepLockAndSkipSingleCase() {
        output.caps = true
        controller.lockShift()
        controller.space()
        assertEquals(Shift.LOCKED, controller.shift)
        controller.setStyle(LetterStyle.NEGATIVE_CIRCLED, LetterStyle.NEGATIVE_CIRCLED.base)
        controller.open()
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun keysTypeTheStyle() {
        controller.setStyle(LetterStyle.FRAKTUR, LetterStyle.FRAKTUR.base)
        tapShift()
        type("hi1 ")
        assertEquals("ℌ𝔦1 ", typed())
        style(LetterStyle.FULLWIDTH)
        output.time += 2_000
        space()
        tap('.')
        assertEquals("ℌ𝔦1 　．", typed())
    }

    @Test
    fun tableEditsGoThroughTheModel() {
        session("ab", 2)
        assertTrue(controller.commitText("→"))
        assertEquals(listOf("begin", "finish", "commit:→", "end"), output.calls)
        controller.deleteBefore()
        controller.enter()
        assertEquals("ab\n", typed())
        assertEquals(1, output.deletes)
        assertEquals(1, output.enters)
        assertEquals(1, output.finishes)
        deliver()
        assertEquals(1, output.finishes)
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun spaceJoinsANonEmptyRunAndCommitsWithAnEmptyRun() {
        space()
        assertEquals("", controller.run.toString())
        assertEquals("commit: ", output.calls.last { it.startsWith("commit:") })
        type("a b")
        assertEquals("a b", controller.run.toString())
        assertEquals(" a b", typed())
        assertEquals("a b", composing())
    }

    @Test
    fun upsideDownTypesTheRunBackwardsWithTheCursorAtItsEnd() {
        session("say ", 4)
        style(LetterStyle.UPSIDE_DOWN)
        type("hi")
        deliver()
        assertEquals("say ᴉɥ", typed())
        assertEquals("ᴉɥ", composing())
        assertEquals(6, controller.selectionEnd)
        space()
        type("you")
        deliver()
        assertEquals("say noʎ ᴉɥ", typed())
        assertEquals(typed().length, controller.selectionEnd)
        backspace()
        deliver()
        assertEquals("say oʎ ᴉɥ", typed())
        assertEquals("hi yo", controller.run.toString())
        controller.finishRun()
        deliver()
        assertEquals("say oʎ ᴉɥ", typed())
        assertEquals("", composing())
    }

    @Test
    fun upsideDownKeepsSpacesAroundTheRunWhereTheyWereTyped() {
        session("say", 3)
        style(LetterStyle.UPSIDE_DOWN)
        space()
        type("hi")
        space()
        deliver()
        assertEquals("say ᴉɥ ", typed())
        assertEquals(typed().length, controller.selectionEnd)
        style(LetterStyle.BOLD)
        type("you")
        deliver()
        assertEquals("say ᴉɥ " + LetterStyles.render("you", LetterStyle.BOLD.base), typed())
    }

    @Test
    fun upsideDownComposesFromTheFirstLetterInAnUndecidedSession() {
        output.reset("", 0)
        controller.startSession(-1, -1, restarting = false)
        style(LetterStyle.UPSIDE_DOWN)
        type("hello")
        deliver()
        assertEquals("ollǝɥ", typed())
        assertEquals("hello", controller.run.toString())
        assertTrue(output.calls.none { it.startsWith("commit") })
    }

    @Test
    fun upsideDownTwiceGivesTheSelectionBack() {
        session("say bad now", 4, 7)
        style(LetterStyle.UPSIDE_DOWN)
        controller.restyleSelection()
        deliver()
        assertEquals("say pɐq now", typed())
        controller.restyleSelection()
        deliver()
        assertEquals("say bad now", typed())
    }

    @Test
    fun switchingToAndFromUpsideDownTurnsTheRunAround() {
        type("abc")
        style(LetterStyle.UPSIDE_DOWN)
        assertEquals("ɔqɐ", typed())
        style(LetterStyle.BOLD)
        assertEquals(LetterStyles.render("abc", LetterStyle.BOLD.base), typed())
        assertEquals(typed(), composing())
    }

    @Test
    fun upsideDownTurnsASelectionAround() {
        session("say hello now", 4, 9)
        style(LetterStyle.UPSIDE_DOWN)
        controller.restyleSelection()
        deliver()
        assertEquals("say ollǝɥ now", typed())
        assertEquals(4, controller.selectionStart)
        assertEquals(9, controller.selectionEnd)
    }

    @Test
    fun restyleOfAMultiWordRunKeepsCaseAndSpaces() {
        tapShift()
        type("hi")
        space()
        tapShift(after = 2_000)
        type("anna")
        style(LetterStyle.BOLD)
        assertEquals("𝐇𝐢 𝐀𝐧𝐧𝐚", typed())
        style(LetterStyle.SQUARED)
        assertEquals("🄷🄸 🄰🄽🄽🄰", typed())
        style(LetterStyle.BOLD)
        assertEquals("𝐇𝐢 𝐀𝐧𝐧𝐚", typed())
        assertEquals(typed(), composing())
    }

    @Test
    fun chipTapAfterALetterRestylesTheWholeRun() {
        type("ab")
        style(LetterStyle.DOUBLE_STRUCK)
        assertEquals("𝕒𝕓", typed())
        assertEquals("ab", controller.run.toString())
        assertEquals(1, output.finishes)
    }

    @Test
    fun chipTapAfterATrailingSpaceAppliesToWhatComesNext() {
        type("ab ")
        style(LetterStyle.BOLD)
        assertEquals("", controller.run.toString())
        assertEquals("ab ", typed())
        assertEquals("", composing())
        tap('c')
        assertEquals("ab 𝐜", typed())
        assertEquals("𝐜", composing())
        style(LetterStyle.SCRIPT)
        assertEquals("ab 𝒸", typed())
    }

    @Test
    fun backspaceOverTheTrailingSpaceRestylesTheWholeRunAgain() {
        type("ab ")
        backspace()
        style(LetterStyle.BOLD)
        assertEquals("𝐚𝐛", typed())
        assertEquals("ab", controller.run.toString())
    }

    @Test
    fun backspacePopsLettersAndSpacesThenDeletes() {
        session("xy", 2)
        type("a b")
        backspace()
        assertEquals("xya ", typed())
        backspace()
        backspace()
        assertEquals("xy", typed())
        assertEquals("", controller.run.toString())
        assertEquals(listOf("begin", "compose:", "finish", "end"), output.calls.takeLast(4))
        assertEquals(0, output.deletes)
        backspace()
        assertEquals("x", typed())
        assertEquals(1, output.deletes)
    }

    @Test
    fun enterFinishesTheRunBeforeTheAction() {
        type("ab")
        controller.keyDown('\n')
        controller.enterKey()
        assertEquals("ab\n", typed())
        assertEquals("", controller.run.toString())
        assertEquals(listOf("begin", "finish", "enter", "end"), output.calls.takeLast(4))
    }

    @Test
    fun theRunRollsOverAt150Characters() {
        repeat(150) {
            tap('a')
            deliver()
        }
        assertEquals(150, controller.run.length)
        val finishes = output.finishes
        tap('b')
        assertEquals("b", controller.run.toString())
        assertEquals(finishes + 1, output.finishes)
        assertEquals(listOf("begin", "finish", "compose:b", "end"), output.calls.takeLast(4))
        assertEquals("b", composing())
        assertEquals(151, typed().length)
        deliver()
        assertEquals("b", controller.run.toString())
    }

    @Test
    fun punctuationJoinsTheRun() {
        type("she")
        tap('/')
        type("her")
        tap(',')
        tap('&')
        tap('\'')
        assertEquals("she/her,&'", controller.run.toString())
        style(LetterStyle.FULLWIDTH)
        tap('!')
        assertEquals("ｓｈｅ／ｈｅｒ，＆＇！", typed())
    }

    @Test
    fun lateUpdatesIncludingABackspaceReversalKeepTheRun() {
        type("abc")
        backspace()
        tap('d')
        val finishes = output.finishes
        deliver()
        assertEquals("abd", controller.run.toString())
        assertEquals(finishes, output.finishes)
        tap('e')
        assertEquals("abde", typed())
        assertEquals("abde", composing())
    }

    @Test
    fun typeSpaceTypeBeforeAnyUpdate() {
        type("ab c")
        val finishes = output.finishes
        deliver()
        assertEquals("ab c", controller.run.toString())
        assertEquals(finishes, output.finishes)
    }

    @Test
    fun typingRightAfterEnterKeepsOneRun() {
        tap('x')
        deliver()
        controller.enterKey()
        type("abc")
        val finishes = output.finishes
        while (output.updates.isNotEmpty()) {
            deliverOne()
            assertEquals("abc", controller.run.toString())
        }
        assertEquals(finishes, output.finishes)
        tap('d')
        assertEquals("x\nabcd", typed())
        assertEquals("abcd", composing())
    }

    @Test
    fun typingRightAfterRepeatedBackspacesKeepsOneRun() {
        session("hello", 5)
        tap('x')
        deliver()
        backspace()
        backspace()
        backspace()
        backspace()
        type("abc")
        val finishes = output.finishes
        while (output.updates.isNotEmpty()) {
            deliverOne()
            assertEquals("abc", controller.run.toString())
        }
        assertEquals(finishes, output.finishes)
        tap('d')
        assertEquals("heabcd", typed())
        assertEquals("abcd", composing())
    }

    @Test
    fun typingRightAfterEnterIgnoresTheFinishedRunsLateUpdates() {
        tap('x')
        deliver()
        controller.enterKey()
        deliver()
        type("ab")
        controller.enterKey()
        tap('c')
        val finishes = output.finishes
        while (output.updates.isNotEmpty()) {
            deliverOne()
            assertEquals("c", controller.run.toString())
        }
        assertEquals(finishes, output.finishes)
        tap('d')
        assertEquals("x\nab\ncd", typed())
        assertEquals("cd", composing())
        deliver()
        assertEquals("cd", controller.run.toString())
    }

    @Test
    fun aRunBackspacedAwayRightAfterEnterKeepsTheNextRun() {
        tap('x')
        deliver()
        controller.enterKey()
        tap('a')
        backspace()
        type("bc")
        val finishes = output.finishes
        while (output.updates.isNotEmpty()) {
            deliverOne()
            assertEquals("bc", controller.run.toString())
        }
        assertEquals(finishes, output.finishes)
        tap('d')
        assertEquals("x\nbcd", typed())
        assertEquals("bcd", composing())
    }

    @Test
    fun aStaleSelectionIsNotAdoptedWhileBackspacesArePending() {
        session("abcde", 5)
        tap('f')
        deliver()
        controller.finishRun()
        deliver()
        backspace()
        backspace()
        deliverOne()
        tap('x')
        val finishes = output.finishes
        while (output.updates.isNotEmpty()) {
            deliverOne()
            assertEquals("x", controller.run.toString())
        }
        assertEquals(finishes, output.finishes)
        tap('y')
        assertEquals("abcdxy", typed())
        assertEquals("xy", composing())
    }

    @Test
    fun typingOverASelectionStaysOneRun() {
        session("0123456789", 3, 8)
        type("ab")
        val finishes = output.finishes
        deliver()
        assertEquals("ab", controller.run.toString())
        assertEquals(finishes, output.finishes)
        assertEquals("012ab89", typed())
        assertEquals("ab", composing())
    }

    @Test
    fun aTableCommitBeforeStylesTypingIsNotAnOutsideMove() {
        controller.commitText("→")
        type("ab")
        val finishes = output.finishes
        deliver()
        assertEquals("ab", controller.run.toString())
        assertEquals(finishes, output.finishes)
        assertEquals("→ab", typed())
    }

    @Test
    fun anOutsideTapResetsTheRunAndChecksCaps() {
        type("ab")
        deliver()
        output.caps = true
        output.tap(0)
        deliver()
        assertEquals("", controller.run.toString())
        assertEquals("", composing())
        assertEquals(Shift.ONCE, controller.shift)
        tap('c')
        assertEquals("Cab", typed())
        assertEquals("C", composing())
    }

    @Test
    fun anOutsideTapThatDropsComposingResetsTheRun() {
        type("ab")
        deliver()
        output.tap(1, keepsComposing = false)
        deliver()
        assertEquals("", controller.run.toString())
        tap('c')
        assertEquals("acb", typed())
    }

    @Test
    fun truncationFinishesTheRun() {
        output.maxLength = 3
        style(LetterStyle.BOLD)
        tap('a')
        deliver()
        assertEquals("a", controller.run.toString())
        tap('b')
        deliver()
        assertEquals("", controller.run.toString())
        assertEquals(3, typed().length)
        assertEquals("", composing())
    }

    @Test
    fun anUndecidedSessionCommitsDirectly() {
        output.reset("", 0)
        controller.startSession(-1, -1, restarting = false)
        tap('a')
        assertEquals("", controller.run.toString())
        assertTrue("commit:a" in output.calls)
        deliver()
        tap('b')
        assertEquals("b", controller.run.toString())
        assertEquals("ab", typed())
    }

    @Test
    fun directModeIsDetectedFinishesOnceAndClearsTheRun() {
        output.composes = false
        tap('a')
        val finishes = output.finishes
        deliver()
        assertEquals(finishes + 1, output.finishes)
        assertEquals("", controller.run.toString())
        type("b c")
        assertEquals("ab c", typed())
        assertEquals(listOf("commit:b", "commit: ", "commit:c"), output.calls.filter { it.startsWith("commit:") })
        style(LetterStyle.BOLD)
        tap('d')
        assertEquals("ab c𝐝", typed())
        deliver()
        assertEquals(finishes + 1, output.finishes)
    }

    @Test
    fun aThenBackspaceWithOnlyTheFinalUpdateDoesNotEnterDirectMode() {
        tap('a')
        backspace()
        output.updates.removeFirst()
        deliver()
        tap('b')
        assertEquals("compose:b", output.calls.last())
        assertEquals("b", controller.run.toString())
    }

    @Test
    fun aFalseReturnClearsTheRun() {
        type("ab")
        output.alive = false
        val finishes = output.finishes
        tap('c')
        assertEquals("", controller.run.toString())
        assertEquals(finishes, output.finishes)
    }

    @Test
    fun foreignComposingIsFinishedOnce() {
        session("hello", 5)
        controller.updateSelection(5, 5, 0, 5)
        controller.updateSelection(5, 5, 0, 5)
        assertEquals(1, output.finishes)
        controller.updateSelection(5, 5, -1, -1)
        controller.updateSelection(5, 5, 0, 5)
        assertEquals(2, output.finishes)
    }

    @Test
    fun theFirstEditOfASessionWithNoUpdateFinishesOnce() {
        type("ab")
        assertEquals(listOf("begin", "finish", "compose:a", "end", "compose:ab"), output.calls)
        session("", 0)
        controller.updateSelection(0, 0, -1, -1)
        output.calls.clear()
        tap('c')
        assertEquals(listOf("compose:c"), output.calls)
    }

    @Test
    fun doubleSpaceTypesAPeriodInTime() {
        type("ok")
        space()
        output.time += 500
        space()
        assertEquals("ok. ", typed())
        assertEquals("ok. ", controller.run.toString())
        type("x")
        output.time += 500
        space()
        output.time += 1_200
        space()
        assertEquals("ok. X  ", typed())
    }

    @Test
    fun doubleSpaceNeedsALetterOrDigitBefore() {
        type("a,")
        space()
        space()
        assertEquals("a,  ", typed())
        session("", 0)
        type("7")
        space()
        space()
        assertEquals("7. ", typed())
    }

    @Test
    fun doubleSpaceIsClearedByOtherKeys() {
        type("a")
        space()
        tapShift(after = 10)
        space()
        assertEquals("a  ", typed())
        session("", 0)
        type("ok")
        space()
        controller.keyDown('x')
        space()
        assertEquals("ok  ", typed())
    }

    @Test
    fun doubleSpaceNeverTriggersWithAnEmptyRun() {
        space()
        space()
        assertEquals("  ", typed())
    }

    @Test
    fun automaticCapitalsFollowTheDoubleSpacePeriod() {
        type("ok")
        space()
        output.caps = true
        space()
        assertEquals("ok. ", typed())
        assertEquals(Shift.ONCE, controller.shift)
        style(LetterStyle.BOLD)
        assertEquals("", controller.run.toString())
        tap('n')
        assertEquals("ok. 𝐍", typed())
        assertEquals(Shift.OFF, controller.shift)
    }

    @Test
    fun automaticCapitalsOnOpenOnlyWhenTheFieldAsks() {
        controller.open()
        assertEquals(Shift.OFF, controller.shift)
        output.caps = true
        controller.open()
        assertEquals(Shift.ONCE, controller.shift)
    }

    @Test
    fun heldKeyPeeksTheCaseCapturedOnDown() {
        style(LetterStyle.BOLD)
        tapShift()
        controller.keyDown('a')
        controller.shiftDown()
        controller.shiftUp()
        assertEquals(0x1D400, controller.heldCodePoint('a'))
        controller.key('a')
        controller.keyDown('b')
        assertEquals(0x1D41B, controller.heldCodePoint('b'))
        assertEquals(0x1D7CF, controller.heldCodePoint('1'))
    }

    @Test
    fun heldHoleKeyPeeksThePlainCharacter() {
        style(LetterStyle.ITALIC)
        controller.keyDown('7')
        assertEquals('7'.code, controller.heldCodePoint('7'))
        controller.keyDown('h')
        assertEquals(0x210E, controller.heldCodePoint('h'))
    }

    @Test
    fun accessibilityPeekFollowsTheShiftState() {
        style(LetterStyle.FRAKTUR)
        assertEquals(0x1D51E, controller.accessibilityCodePoint('a'))
        controller.shiftAccessibilityClick()
        assertEquals(0x212D, controller.accessibilityCodePoint('c'))
        assertEquals(Shift.ONCE, controller.shift)
        style(LetterStyle.SUBSCRIPT)
        assertEquals(0x2090, controller.accessibilityCodePoint('a'))
    }

    @Test
    fun popupPunctuationJoinsTheRunInFullwidth() {
        style(LetterStyle.FULLWIDTH)
        type("she")
        controller.keyDown('.')
        controller.key('/')
        type("her")
        assertEquals("she/her", controller.run.toString())
        assertEquals("ｓｈｅ／ｈｅｒ", composing())
        controller.keyDown('.')
        controller.key('|')
        assertEquals("ｓｈｅ／ｈｅｒ｜", composing())
    }

    private companion object {
        const val DOUBLE_TAP = 300L
    }
}
