package vadiole.unicode.ui.favorites

import androidx.recyclerview.widget.RecyclerView.ViewHolder
import androidx.recyclerview.widget.SimpleItemAnimator
import vadiole.unicode.ui.common.SpringAnimator

class FavoritesMoveAnimator : SimpleItemAnimator() {
    private val moves = HashMap<ViewHolder, Move>()
    private var running = 0

    var dragged: ViewHolder? = null

    init {
        supportsChangeAnimations = false
    }

    private inner class Move(val holder: ViewHolder) {
        var isRunning = false
        val spring = SpringAnimator(STIFFNESS, onUpdate = { holder.itemView.translationY = it }, onEnd = { canceled ->
            if (!canceled) finish(this)
        })
    }

    override fun animateMove(holder: ViewHolder, fromX: Int, fromY: Int, toX: Int, toY: Int): Boolean {
        val view = holder.itemView
        if (holder === dragged) {
            dispatchMoveFinished(holder)
            return false
        }
        val deltaY = fromY - toY + view.translationY
        val move = moves[holder]
        if (deltaY == 0f && move?.isRunning != true) {
            dispatchMoveFinished(holder)
            return false
        }
        (view as? FavoriteCell)?.stopSettle()
        val current = move ?: Move(holder).also { moves[holder] = it }
        if (current.isRunning) {
            dispatchMoveFinished(holder)
        } else {
            current.isRunning = true
            running++
        }
        view.translationY = deltaY
        current.spring.value = deltaY
        current.spring.animateTo(0f)
        return false
    }

    private fun finish(move: Move) {
        if (!move.isRunning) return
        move.isRunning = false
        moves.remove(move.holder)
        running--
        dispatchMoveFinished(move.holder)
        if (running == 0) dispatchAnimationsFinished()
    }

    fun handOff(item: ViewHolder): Float {
        val move = moves[item] ?: return 0f
        val velocity = move.spring.velocity
        move.spring.cancel()
        finish(move)
        return velocity
    }

    override fun endAnimation(item: ViewHolder) {
        val move = moves[item] ?: return
        move.spring.cancel()
        item.itemView.translationY = 0f
        finish(move)
    }

    override fun endAnimations() {
        for (move in moves.values) {
            move.spring.cancel()
            move.holder.itemView.translationY = 0f
            running--
            dispatchMoveFinished(move.holder)
        }
        moves.clear()
        dispatchAnimationsFinished()
    }

    override fun isRunning(): Boolean = running > 0

    override fun runPendingAnimations() = Unit

    override fun animateRemove(holder: ViewHolder): Boolean {
        dispatchRemoveFinished(holder)
        return false
    }

    override fun animateAdd(holder: ViewHolder): Boolean {
        dispatchAddFinished(holder)
        return false
    }

    override fun animateChange(oldHolder: ViewHolder, newHolder: ViewHolder?, fromLeft: Int, fromTop: Int, toLeft: Int, toTop: Int): Boolean {
        dispatchChangeFinished(oldHolder, true)
        if (newHolder != null && newHolder !== oldHolder) dispatchChangeFinished(newHolder, false)
        return false
    }

    private companion object {
        const val STIFFNESS = 700f
    }
}
