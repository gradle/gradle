package com.example;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

@Flaky
public class FlakyIntegrationTest {

    @Test
    public void passesWhenRetried() throws IOException {
        Path marker = Paths.get("build/flaky-test-has-run");
        if (!Files.exists(marker)) {
            Files.createFile(marker);
            throw new IllegalStateException("Fails the first time it runs");
        }
    }
}
