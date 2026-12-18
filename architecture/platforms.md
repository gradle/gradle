<!-- 
  -- Note: this file contains a generated diagram. Use `./gradlew :architectureDoc` to generate 
  -->

# Gradle platform architecture

Gradle is arranged into coarse-grained components called "architecture modules" and "platforms".
See [ADR4](standards/0004-use-a-platform-architecture.md) for a definition of these terms.

The diagram below shows the current set of architecture modules and platforms:

<!-- This diagram is generated. Use `./gradlew :architectureDoc` to update it -->
```mermaid
    graph TD

    subgraph core["core platform"]

        core_runtime["core-runtime module"]
        style core_runtime stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;

        entry_points["entry-points module"]
        style entry_points stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;

        core_configuration["core-configuration module"]
        style core_configuration stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;

        core_execution["core-execution module"]
        style core_execution stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;
    end
    style core fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;

    documentation["documentation module"]
    style documentation stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;

    ide["ide module"]
    style ide stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;

    observability["observability module"]
    style observability stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;

    subgraph reporting_plugins["reporting-plugins platform"]
    end
    style reporting_plugins fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;
    reporting_plugins --> core

    subgraph essential_plugins["essential-plugins platform"]
    end
    style essential_plugins fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;
    essential_plugins --> core

    subgraph software["software platform"]
    end
    style software fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;
    software --> core
    software --> reporting_plugins
    software --> essential_plugins

    subgraph jvm["jvm platform"]
    end
    style jvm fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;
    jvm --> core
    jvm --> reporting_plugins
    jvm --> software

    subgraph plugin_dev["plugin-dev platform"]
    end
    style plugin_dev fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;
    plugin_dev --> core
    plugin_dev --> jvm

    subgraph dsl["dsl platform"]
    end
    style dsl fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;
    dsl --> core
    dsl --> software
    dsl --> jvm
    dsl --> plugin_dev

    subgraph native["native platform"]
    end
    style native fill:#c2e0f4,stroke:#3498db,stroke-width:2px,color:#000;
    native --> core
    native --> software

    enterprise["enterprise module"]
    style enterprise stroke:#1abc9c,fill:#b1f4e7,stroke-width:2px,color:#000;
```

## Platforms

### Core automation platform

This is a general-purpose automation platform which takes care of the efficient definition and execution of work, such as tasks.
This platform is agnostic to what exactly the purpose of the work is.
It might be creating an application, setting up development environments, orchestrating deployments, running simulations, etc.

This platform does not provide special support for a particular kind of automation. This is the responsibility of other platforms.

It is made up of 4 architecture modules:

- **core-runtime**: Provides the runtimes or "containers" in which code runs. These runtimes include the Gradle client, the daemon and the worker processes. This is the base module on which all other architecture modules depend.
- **core-configuration**: Allows the build structure and work, such as tasks, to be specified. This includes the project model, the DSL, plugin resolution and so on.
- **core-execution**: Runs the work efficiently. This includes scheduling, execution, caching and so on.
- **entry-points**: The programs that users start to run Gradle. This includes the Gradle wrapper, the `gradle` command and its command-line parser, and the Tooling API, which IDEs and other tools use to run builds.

### Reporting plugins platform

This is a platform that builds on the core platform to provide the `reporting-base` plugin with the reporting extension and the public reporting API, and the `build-dashboard` plugin.

### Essential plugins platform

This is a platform that builds on the core automation platform to provide the plugins that are applied to every build, regardless of what it builds.
This includes the help and wrapper plugins.

### Software development platform

This is a general purpose platform that builds on the core automation platform to add support for the automation of software development.
This includes work such as compiling, testing and documenting software, plus sharing that software via publishing and dependency management.
This platform is agnostic to what kind of software is being developed.
It might be Java or Kotlin libraries running on the JVM, Gradle plugins, Android or iOS applications, C++ libraries, and so on.

This platform does not provide special support for a particular language or ecosystem.

### JVM platform

This is a platform that builds on the core and software platforms to add support for developing software that runs on the JVM.
This includes software that is implemented using Java, Kotlin or some other JVM language.

This platform provides specific support for Java, Groovy and Scala, and includes the foojay toolchain plugin.

### Plugin development platform

This is a platform that builds on the core, software and JVM platforms to add support for extending Gradle by implementing and testing plugins.

This platform includes the plugin publishing plugin and the plugin portal.

### Native platform

This is a platform that builds on the core and software platforms to add support for developing native software.

This platform provides specific support for Swift, C++ and C.

### DSL platform

This is a platform that builds on the core, software, JVM and plugin development platforms. It provides the Groovy DSL, the Kotlin DSL and the Declarative DSL. This covers the Groovy script compiler, the base classes of Groovy build scripts, Groovy precompiled script plugins, the Kotlin DSL plugins, Kotlin precompiled script plugins, the Declarative DSL schema, evaluator and script plugin factory, and the tooling models that IDEs use for Kotlin and Declarative build scripts. Core keeps the DSL-agnostic parts, such as script sources and the selection of a DSL by file extension.

## Cross-cutting architecture modules

There are some additional cross-cutting architecture modules that aren't platforms:

### Enterprise integration

Provides cross-cutting integration with Gradle's commercial product.

### IDE integration

Provides cross-cutting integration with IDEs and other tooling.

### Observability

Provides cross-cutting support for reporting what happens during a build. This includes logging, build operations, the Problems API, their implementations, the rendering of problems and the shared HTML report rendering.

### Build infrastructure

Provides build logic, libraries, test suites and infrastructure to support developing and releasing Gradle.

### Documentation

Provides cross-cutting Gradle documentation and samples, along with the infrastructure to write, test, publish and host the documentation.

## Structure

Each platform and module has its own source directory under [platforms/](../platforms).
In these source directories, you will find the Gradle projects that make up the platform or module.

The platforms and modules are defined using a DSL in [settings.gradle.kts](../settings.gradle.kts)

Each platform and module can contribute code to the [Gradle runtimes](runtimes.md) and [Build state model](build-state-model.md).
