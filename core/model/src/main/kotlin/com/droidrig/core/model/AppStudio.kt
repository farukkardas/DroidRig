package com.droidrig.core.model

enum class StudioAction { LIST, CREATE, READ, WRITE, BUILD, INSTALL, VERIFY }

data class StudioRequest(
    val action: StudioAction,
    val project: String = "",
    val file: String = "MainActivity.java",
    val source: String = "",
    val buildId: String = "",
    val click: String = "",
    val expect: String = "",
) {
    init {
        require(action == StudioAction.LIST || (project.length <= 40 &&
            project.matches(Regex("[\\p{L}\\p{N}][\\p{L}\\p{M}\\p{N} _-]*")))) {
            "Use a project name of up to 40 letters, numbers, spaces, underscores or hyphens."
        }
        require(file.matches(Regex("[A-Za-z][A-Za-z0-9_]{0,60}[.]java")) && file != "ProbeActivity.java") {
            "Choose a simple Java file name, for example MainActivity.java."
        }
        require(source.length <= 100_000) { "Source exceeds 100,000 characters." }
        require(click.length <= 100 && expect.length <= 160) { "Test labels are too long." }
        if (action == StudioAction.INSTALL || action == StudioAction.VERIFY) {
            require(buildId.matches(Regex("[a-f0-9]{64}"))) { "Provide the SHA-256 buildId returned by build." }
        }
    }
}

interface AppStudio {
    suspend fun run(request: StudioRequest): ToolExecutionOutput
}
