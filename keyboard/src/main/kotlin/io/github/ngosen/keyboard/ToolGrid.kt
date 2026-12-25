package io.github.ngosen.keyboard

import io.github.ngosen.keyboard.Toolbar.Tool

/**
 * The tools in the grid on the keyboard as the user put them: every one in [order], those [hidden]
 * too, so one shown again goes back to its place. The bar's buttons are chosen apart ([Toolbar]).
 */
data class ToolGrid(val order: List<Tool> = Toolbar.CHOICES, val hidden: Set<Tool> = emptySet()) {
    /** The tools to show of those [allowed] in the field and on the phone now. */
    fun shown(allowed: Set<Tool>): List<Tool> = order.filter { it in allowed && it !in hidden }

    /** [tool] dropped at [slot] among the others [seen]; those out of sight keep their neighbours. */
    fun move(tool: Tool, slot: Int, seen: Set<Tool>): ToolGrid {
        val moved = Toolbar.move(order, tool, slot, seen, order.size + 1)
        // Put back where it was, it must not jump over a neighbour out of sight.
        return if (moved.filter { it in seen } == order.filter { it in seen }) this else copy(order = moved)
    }

    fun hide(tool: Tool): ToolGrid = if (canHide(tool)) copy(hidden = hidden + tool) else this

    fun show(tool: Tool): ToolGrid = copy(hidden = hidden - tool)

    fun encode(): String = order.joinToString(",") { if (it in hidden) HIDDEN + it.id else it.id }

    companion object {
        private const val HIDDEN = "-"

        /** The settings always stay: they lead back to every tool hidden. */
        fun canHide(tool: Tool): Boolean = tool != Tool.SETTINGS

        /** The grid stored as [text]; tools it does not know, from a later version, stand last. */
        fun decode(text: String?): ToolGrid {
            if (text == null) return ToolGrid()
            val order = mutableListOf<Tool>()
            val hidden = mutableSetOf<Tool>()
            for (id in text.split(',')) {
                val tool = Toolbar.CHOICES.find { it.id == id.removePrefix(HIDDEN) } ?: continue
                if (tool in order) continue
                order += tool
                if (id.startsWith(HIDDEN) && canHide(tool)) hidden += tool
            }
            return ToolGrid(order + (Toolbar.CHOICES - order.toSet()), hidden)
        }
    }
}
