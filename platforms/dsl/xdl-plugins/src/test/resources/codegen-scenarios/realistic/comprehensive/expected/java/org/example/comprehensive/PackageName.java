package org.example.comprehensive;

import org.gradle.api.xdl.ConfigurationNode;

public record PackageName(String value) {
    public static PackageName from(ConfigurationNode node$) {
        return new PackageName(node$.asString());
    }
}
