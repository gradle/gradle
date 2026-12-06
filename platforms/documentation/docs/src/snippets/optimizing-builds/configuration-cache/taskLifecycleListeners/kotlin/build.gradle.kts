// tag::task-lifecycle-listeners[]
abstract class ExecFailureDetails : TaskLifecycleListener<Exec> { // <1>
    private var startTime = 0L // <2>

    override fun beforeExecution(task: Exec) { // <3>
        startTime = System.currentTimeMillis()
    }

    override fun afterExecution(task: Exec, state: TaskState) { // <4>
        if (state.failure != null) {
            println("Command: ${task.commandLine.joinToString(" ")}")
            println("Working directory: ${task.workingDir}")
            println("Failed after ${System.currentTimeMillis() - startTime} ms")
        }
    }
}

tasks.withType<Exec>().addLifecycleListener(ExecFailureDetails::class.java) // <5>
// end::task-lifecycle-listeners[]

tasks.register<Exec>("runTool") {
    // Runs Tool.java with the JVM of the build, so the task fails the same way on every platform
    executable = ProcessHandle.current().info().command().get()
    args("Tool.java")
}
