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

package xdl.gradleplugin.internal

/**
 * The names that the generator mints, and no schema declares, for:
 *
 * - the variables of a generated body;
 * - the method into which the generator moves a wrapper record's extraction ([extractor]);
 * - the implementation class of a constructible facade ([IMPL]);
 * - the component of a value record ([VALUE_COMPONENT]).
 *
 * Each of them but [VALUE_COMPONENT] carries a `$`; see `docs/specs/generated-java-names.md` §3.1 and §3.2.
 *
 * Deliberate: the names are in this module, and not in `:xdl-conventions` (`docs/specs/conventions-charter.md` §4).
 *
 * Only this object spells the names, since a `$` before a name or a `{` starts a template in a Kotlin string. The
 * template reads a variable of that name where one is in scope.
 */
internal object MintedNames {
    private const val SUFFIX = "\$"

    /** The `ConfigurationNode` parameter of a generated `from` and of an implementation's constructor. */
    const val NODE = "node$SUFFIX"

    /** The `ProviderFactory` parameter of a two-argument `from` and of an implementation's constructor. */
    const val PROVIDERS = "providers$SUFFIX"

    /**
     * The implementation class that each constructible facade nests, public as a member of an interface and not API.
     *
     * Deliberate: its name carries the `$`, and is not a plain name in the escape set of `JavaNames`; see
     * `docs/specs/generated-java-names.md` §3.3.
     */
    const val IMPL = "Impl$SUFFIX"

    /**
     * The component of a value record, such as `record Port(int value)` or `record ListValue(List<Dep> value)`. It is
     * the only minted name with no `$` (`docs/specs/generated-java-names.md` §3.4).
     */
    const val VALUE_COMPONENT = "value"

    /**
     * Whether [VALUE_COMPONENT] obscures the Java spelling [reference] inside a value record. The component can obscure
     * only the first segment, since Java reads a qualified name from its first segment (JLS 6.5.2).
     */
    fun obscuredBy(reference: String): Boolean = reference.substringBefore('.') == VALUE_COMPONENT

    /**
     * The private static method of a union that holds the extraction of the payload of the wrapper record
     * [wrapperName]. The generator moves the extraction there where [VALUE_COMPONENT] would obscure it ([obscuredBy],
     * `docs/specs/generated-java-names.md` §3.4). The wrapper's `from` calls the method by its simple name, which is
     * in scope in a nested type's body (JLS 6.5.7.1).
     */
    fun extractor(wrapperName: String): String = wrapperName + SUFFIX + "extract"

    /** The private field of an implementation class for the property whose escaped Java name is [javaName]. */
    fun field(javaName: String): String = javaName + SUFFIX

    /**
     * The local into which an implementation's constructor reads the value of the property whose escaped Java name is
     * [javaName], before a `Provider` wraps it.
     *
     * Deliberate: the `$` stands before `Value`, not at the end. There, the local of a property `port` would be
     * `portValue$`, the [field] of a property `portValue`.
     */
    fun local(javaName: String): String = javaName + SUFFIX + "Value"

    /**
     * The parameter of an element lambda nested in [depth] other lambdas. Each depth has a name of its own, since Java
     * forbids a lambda parameter to take the name of a parameter of an enclosing lambda.
     */
    fun lambda(depth: Int): String = if (depth == 0) "n$SUFFIX" else "n$depth$SUFFIX"
}
