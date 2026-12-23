package org.gradle.jvm.dsl;

import org.gradle.api.provider.Provider;
import org.gradle.api.xdl.Facade;

/// Capability contract shared by all JVM project types.
public interface JavaComponent extends Facade {
    /// JDK source/target version. e.g. 8, 17, 21.
    Provider<Integer> javaVersion();
}
