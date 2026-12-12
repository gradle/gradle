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

package org.gradle.api.xdl;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.gradle.api.Incubating;

/**
 * The read-only view of one evaluated XDL node, through which a generated facade reads its
 * properties. The Gradle runtime supplies the implementation over the evaluator's value.
 * A generated facade calls the accessor of a node's kind; calling an accessor of another kind,
 * {@link #asInt} on a {@code Float} node for example, is a programming error.
 *
 * @since 9.10.0
 */
@Incubating
public interface ConfigurationNode {

    /**
     * The value of the property {@code name} of this record node.
     *
     * @throws IllegalStateException when this node is not a record, or has no property {@code name}.
     * @since 9.10.0
     */
    ConfigurationNode field(String name);

    /**
     * The value of the property {@code name} of this record node, or empty when the property is
     * optional and the configuration does not supply it. This is the only absence channel. A generated
     * facade reads every optional property through it, whatever its type, and exposes it as a
     * {@code Provider} with no value.
     *
     * @throws IllegalStateException when this node is not a record.
     * @since 9.10.0
     */
    Optional<ConfigurationNode> findField(String name);

    /**
     * The value of this {@code Int} node.
     *
     * @throws IllegalStateException when this node is not a primitive.
     * @since 9.10.0
     */
    int asInt();

    /**
     * The value of this {@code Bool} node.
     *
     * @throws IllegalStateException when this node is not a primitive.
     * @since 9.10.0
     */
    boolean asBool();

    /**
     * The value of this {@code String} or {@code Symbol} node. A symbol is its name without the
     * leading colon: {@code :debug} reads as {@code "debug"}.
     *
     * @throws IllegalStateException when this node is not a {@code String} or {@code Symbol}.
     * @since 9.10.0
     */
    String asString();

    /**
     * The value of this {@code Float} node.
     *
     * @throws IllegalStateException when this node is not a primitive.
     * @since 9.10.0
     */
    double asFloat();

    /**
     * The elements of this list node, each as {@code element} projects it, in the order of the
     * evaluated list.
     *
     * @throws IllegalStateException when this node is not a list.
     * @since 9.10.0
     */
    <T> List<T> asList(NodeMapper<T> element);

    /**
     * The entries of this map node, in the order of the evaluated map. {@code key} projects each key,
     * and {@code value} each value.
     *
     * @throws IllegalStateException when this node is not a map.
     * @since 9.10.0
     */
    <K, V> Map<K, V> asMap(NodeMapper<K> key, NodeMapper<V> value);

    /**
     * The label of the branch this node's value resolved to, when code reads the node as a union. This
     * vocabulary is the contract of every implementation, since code that reads a union value may
     * switch on it. A label is an XDL name, never a Java one, and takes one of these forms.
     *
     * <ul>
     *   <li>A record: its simple name ({@code "FileSink"}). An alias of the record does not change
     *       it. With {@code type AR = R}, the branch {@code AR} reports {@code "R"}, because a
     *       transparent alias of a record resolves to the record.</li>
     *   <li>A refinement: the alias name the schema's author writes the branch as, whether the
     *       refinement is a Java {@code record} or a {@code Symbol} set {@code enum}. The branch takes
     *       the name of a transparent alias of a refinement. With
     *       {@code type Port = Int where ...; type AP = Port}, the branch {@code AP} reports
     *       {@code "AP"}, not {@code "Port"}.</li>
     *   <li>A primitive: its kind name, {@code "Bool"}, {@code "Int"}, {@code "Float"},
     *       {@code "String"} or {@code "Symbol"}.</li>
     *   <li>A list or a map: its shape, {@code "[]"} for a list and {@code "[:]"} for a map, with
     *       no element type. These are the empty-list and empty-map literals of the configuration
     *       language. A union has at most one list branch and one map branch, so the shape
     *       identifies the branch.</li>
     * </ul>
     *
     * <p>The labels of a union are pairwise distinct. A union alias that the schema's author uses as a
     * branch is not a label, and its branches are labels of the union. A {@code switch}
     * over them has no unreachable arm and no tie-break. With
     * {@code type A = Int | String; type B = A | Bool}, the labels of {@code B} are {@code "Int"},
     * {@code "String"} and {@code "Bool"}.
     *
     * @since 9.10.0
     */
    String resolvedBranch();
}
