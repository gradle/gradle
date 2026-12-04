package org.example.comprehensive;

import org.gradle.api.provider.Provider;
import org.gradle.api.xdl.Facade;

public interface HasName extends Facade {
    Provider<String> name();
}
