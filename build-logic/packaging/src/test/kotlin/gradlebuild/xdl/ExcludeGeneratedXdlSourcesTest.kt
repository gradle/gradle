/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package gradlebuild.xdl

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

internal
class ExcludeGeneratedXdlSourcesTest {

    @Test
    fun `generated xdl sources are matched with unix separators`() {
        assertTrue(isGeneratedXdlSource("/repo/build/generated/xdl/java/Dependencies.java"))
    }

    @Test
    fun `generated xdl sources are matched with windows separators`() {
        // Regression test: the raw path contains backslashes, so matching "/generated/xdl/"
        // against it never hits on Windows and Checkstyle/Javadoc saw the generated sources.
        assertTrue(isGeneratedXdlSource("C:\\repo\\build\\generated\\xdl\\java\\Dependencies.java"))
    }

    @Test
    fun `hand-written sources are not matched`() {
        assertFalse(isGeneratedXdlSource("/repo/src/main/java/Foo.java"))
        assertFalse(isGeneratedXdlSource("C:\\repo\\src\\main\\java\\Foo.java"))
    }

    @Test
    fun `a similarly named directory is not matched`() {
        assertFalse(isGeneratedXdlSource("/repo/build/generated/xdlfoo/Foo.java"))
        assertFalse(isGeneratedXdlSource("C:\\repo\\build\\generated\\xdlfoo\\Foo.java"))
    }
}
