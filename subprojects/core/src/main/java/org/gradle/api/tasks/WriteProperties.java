/*
 * Copyright 2016 the original author or authors.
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

package org.gradle.api.tasks;

import com.google.common.base.Preconditions;
import org.gradle.api.DefaultTask;
import org.gradle.api.Incubating;
import org.gradle.api.Transformer;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.internal.provider.DefaultProvider;
import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Provider;
import org.gradle.internal.IoActions;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.gradle.internal.util.PropertiesUtils;
import org.gradle.util.internal.DeferredUtil;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.Callable;

/**
 * Writes a {@link java.util.Properties} in a way that the results can be expected to be reproducible.
 *
 * <p>There are a number of differences compared to how properties are stored:</p>
 * <ul>
 *     <li>no timestamp comment is generated at the beginning of the file</li>
 *     <li>the lines in the resulting files are separated by a pre-set separator (defaults to
 *         {@literal '\n'}) instead of the system default line separator</li>
 *     <li>the properties are sorted alphabetically</li>
 * </ul>
 *
 * <p>Like with {@link java.util.Properties}, Unicode characters are escaped when using the
 * default Latin-1 (ISO-8559-1) encoding.</p>
 *
 * @see java.util.Properties#store(OutputStream, String)
 * @since 3.3
 */
@CacheableTask
@SuppressWarnings("this-escape")
public abstract class WriteProperties extends DefaultTask {

    /**
     * Creates a new {@code WriteProperties} task.
     *
     * @since 3.3
     */
    public WriteProperties() {
        getParameters().getLineSeparator().convention("\n");
        getParameters().getEncoding().convention("ISO_8859_1");
    }

    /**
     * The configurable state of this task, in its lazy form.
     *
     * @since 10.0.0
     */
    @Incubating
    @Internal
    public abstract WritePropertiesParameters getParameters();

    /**
     * Returns an immutable view of properties to be written to the properties file.
     *
     * @since 3.3
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.properties")
    public Map<String, String> getProperties() {
        return getParameters().getProperties().get();
    }

    /**
     * Sets all properties to be written to the properties file replacing any existing properties.
     *
     * @see #properties(Map)
     * @see #property(String, Object)
     * @since 3.3
     */
    public void setProperties(Map<String, Object> properties) {
        getParameters().getProperties().empty();
        properties(properties);
    }

    /**
     * Adds a property to be written to the properties file.
     * <p>
     * A property's value will be coerced to a <code>String</code> with <code>String#valueOf(Object)</code> or a
     * {@link Callable} returning a value to be coerced into a <code>String</code>.
     * </p>
     * <p>
     * Values are not allowed to be null.
     * </p>
     *
     * @param name Name of the property
     * @param value Value of the property
     * @since 3.4
     */
    public void property(final String name, final Object value) {
        checkForNullValue(name, value);
        MapProperty<String, String> properties = getParameters().getProperties();
        if (value instanceof Provider) {
            // Mapped, not wrapped, so that a provider of a task output keeps its producer
            properties.put(name, ((Provider<?>) value).map(new StringValueOf()));
        } else if (DeferredUtil.isDeferred(value)) {
            properties.put(name, new DefaultProvider<>(new DeferredStringValue(name, value)));
        } else {
            properties.put(name, String.valueOf(value));
        }
    }

    /**
     * Adds multiple properties to be written to the properties file.
     * <p>
     * This is a convenience method for calling {@link #property(String, Object)} multiple times.
     * </p>
     *
     * @param properties Properties to be added
     * @see #property(String, Object)
     * @since 3.4
     */
    public void properties(Map<String, Object> properties) {
        for (Map.Entry<String, Object> e : properties.entrySet()) {
            property(e.getKey(), e.getValue());
        }
    }

    /**
     * Returns the line separator to be used when creating the properties file.
     * Defaults to {@literal `\n`}.
     * @since 3.3
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.lineSeparator")
    public String getLineSeparator() {
        return getParameters().getLineSeparator().getOrNull();
    }

    /**
     * Sets the line separator to be used when creating the properties file.
     * @since 3.3
     */
    public void setLineSeparator(String lineSeparator) {
        EagerPropertySupport.setEager(getParameters().getLineSeparator(), lineSeparator);
    }

    /**
     * Returns the optional comment to add at the beginning of the properties file.
     * @since 3.3
     */
    @Nullable
    @Optional
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.comment")
    public String getComment() {
        return getParameters().getComment().getOrNull();
    }

    /**
     * Sets the optional comment to add at the beginning of the properties file.
     * @since 3.3
     */
    public void setComment(@Nullable String comment) {
        EagerPropertySupport.setEager(getParameters().getComment(), comment);
    }

    /**
     * Returns the encoding used to write the properties file. Defaults to {@literal ISO_8859_1}.
     * If set to anything different, unicode escaping is turned off.
     * @since 3.3
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("parameters.encoding")
    public String getEncoding() {
        return getParameters().getEncoding().getOrNull();
    }

    /**
     * Sets the encoding used to write the properties file. Defaults to {@literal ISO_8859_1}.
     * If set to anything different, unicode escaping is turned off.
     * @since 3.3
     */
    public void setEncoding(String encoding) {
        EagerPropertySupport.setEager(getParameters().getEncoding(), encoding);
    }

    /**
     * The output properties file.
     *
     * @since 8.1
     */
    @OutputFile
    public RegularFileProperty getDestinationFile() {
        return getParameters().getDestinationFile();
    }

    /**
     * Write properties.
     *
     * @since 3.3
     */
    @TaskAction
    public void writeProperties() throws IOException {
        Charset charset = Charset.forName(getEncoding());
        File file = getDestinationFile().getAsFile().get();
        OutputStream out = new BufferedOutputStream(new FileOutputStream(file));
        try {
            Properties propertiesToWrite = new Properties();
            propertiesToWrite.putAll(getProperties());
            PropertiesUtils.store(propertiesToWrite, out, getComment(), charset, getLineSeparator());
        } finally {
            IoActions.closeQuietly(out);
        }
    }

    private static void checkForNullValue(String key, @Nullable Object value) {
        Preconditions.checkNotNull(value, "Property '%s' is not allowed to have a null value.", key);
    }

    // Not lambdas: the configuration cache must encode the class when the value comes from a task output
    @NullMarked
    private static class StringValueOf implements Transformer<String, Object> {
        @Override
        public String transform(Object value) {
            return String.valueOf(value);
        }
    }

    @NullMarked
    private static class DeferredStringValue implements Callable<String> {
        private final String name;
        private final Object value;

        DeferredStringValue(String name, Object value) {
            this.name = name;
            this.value = value;
        }

        @Override
        public String call() {
            Object futureValue = DeferredUtil.unpack(value);
            checkForNullValue(name, futureValue);
            return String.valueOf(futureValue);
        }
    }
}
