package com.droidrig.core.tools

import com.droidrig.core.model.AgentTool

class ToolRegistry(
    tools: List<AgentTool>,
) {
    private val map: Map<String, AgentTool> = tools.associateBy { it.definition.name }

    fun allTools(): List<AgentTool> = map.values.toList()

    fun find(name: String): AgentTool? = map[name]
}
