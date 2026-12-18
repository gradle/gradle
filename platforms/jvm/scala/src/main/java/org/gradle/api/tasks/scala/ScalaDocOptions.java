/*
 * Copyright 2009 the original author or authors.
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
package org.gradle.api.tasks.scala;

import org.gradle.api.internal.provider.EagerPropertySupport;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.internal.instrumentation.api.annotations.BackedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ToBeReplacedByLazyProperty;
import org.jspecify.annotations.Nullable;

import java.io.Serializable;
import java.util.List;

/**
 * Options for the ScalaDoc tool.
 * @since 0.8
 */
public abstract class ScalaDocOptions implements Serializable {
    private boolean deprecation = true;
    private boolean unchecked = true;
    private String windowTitle;
    private String docTitle;
    private String header;
    private String footer;
    private String top;
    private String bottom;
    private List<String> additionalParameters;

    // An object that no task attached keeps its values in the fields above. ScalaDoc attaches its options in its
    // constructor, before user code can reach them, so the fields of an attached object hold only the defaults.
    @Nullable
    private ScalaDocOptionsParameters optionsParameters;

    // Called by ScalaDoc
    static void attachToTask(ScalaDocOptions options, ScalaDocOptionsParameters parameters) {
        parameters.getDeprecation().convention(true);
        parameters.getUnchecked().convention(true);
        // No value by default, while a convention can still apply
        parameters.getAdditionalParameters().set((Iterable<String>) null);
        options.optionsParameters = parameters;
    }

    // Read through @BackedByLazyProperty. Null when the options are not attached: then a getter has no lazy property.
    @Nullable
    @SuppressWarnings("unused")
    private ScalaDocOptionsParameters getOptionsParameters() {
        return optionsParameters;
    }

    /**
     * Tells whether to generate deprecation information.
     * @since 0.8
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.deprecation")
    public boolean isDeprecation() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getDeprecation().get() : deprecation;
    }

    /**
     * Sets whether to generate deprecation information.
     * @since 0.8
     */
    public void setDeprecation(boolean deprecation) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            parameters.getDeprecation().set(deprecation);
        } else {
            this.deprecation = deprecation;
        }
    }

    /**
     * Tells whether to generate unchecked information.
     * @since 0.8
     */
    @Input
    @ToBeReplacedByLazyProperty
    @BackedByLazyProperty("optionsParameters.unchecked")
    public boolean isUnchecked() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getUnchecked().get() : unchecked;
    }

    /**
     * Sets whether to generate unchecked information.
     * @since 0.8
     */
    public void setUnchecked(boolean unchecked) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            parameters.getUnchecked().set(unchecked);
        } else {
            this.unchecked = unchecked;
        }
    }

    /**
     * Returns the text to appear in the window title.
     * @since 0.8
     */
    @ToBeReplacedByLazyProperty
    @Nullable @Optional @Input
    @BackedByLazyProperty("optionsParameters.windowTitle")
    public String getWindowTitle() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getWindowTitle().getOrNull() : windowTitle;
    }

    /**
     * Sets the text to appear in the window title.
     * @since 0.8
     */
    public void setWindowTitle(@Nullable String windowTitle) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            EagerPropertySupport.setEager(parameters.getWindowTitle(), windowTitle);
        } else {
            this.windowTitle = windowTitle;
        }
    }

    /**
     * Returns the HTML text to appear in the main frame title.
     * @since 0.8
     */
    @ToBeReplacedByLazyProperty
    @Nullable @Optional @Input
    @BackedByLazyProperty("optionsParameters.docTitle")
    public String getDocTitle() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getDocTitle().getOrNull() : docTitle;
    }

    /**
     * Sets the HTML text to appear in the main frame title.
     * @since 0.8
     */
    public void setDocTitle(@Nullable String docTitle) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            EagerPropertySupport.setEager(parameters.getDocTitle(), docTitle);
        } else {
            this.docTitle = docTitle;
        }
    }

    /**
     * Returns the HTML text to appear in the header for each page.
     * @since 0.8
     */
    @ToBeReplacedByLazyProperty
    @Nullable @Optional @Input
    @BackedByLazyProperty("optionsParameters.header")
    public String getHeader() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getHeader().getOrNull() : header;
    }

    /**
     * Sets the HTML text to appear in the header for each page.
     * @since 0.8
     */
    public void setHeader(@Nullable String header) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            EagerPropertySupport.setEager(parameters.getHeader(), header);
        } else {
            this.header = header;
        }
    }

    /**
     * Returns the HTML text to appear in the footer for each page.
     * @since 0.8
     */
    @ToBeReplacedByLazyProperty
    @Nullable @Optional @Input
    @BackedByLazyProperty("optionsParameters.footer")
    public String getFooter() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getFooter().getOrNull() : footer;
    }

    /**
     * Sets the HTML text to appear in the footer for each page.
     * @since 0.8
     */
    public void setFooter(@Nullable String footer) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            EagerPropertySupport.setEager(parameters.getFooter(), footer);
        } else {
            this.footer = footer;
        }
    }

    /**
     * Returns the HTML text to appear in the top text for each page.
     * @since 0.8
     */
    @ToBeReplacedByLazyProperty
    @Nullable @Optional @Input
    @BackedByLazyProperty("optionsParameters.top")
    public String getTop() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getTop().getOrNull() : top;
    }

    /**
     * Sets the HTML text to appear in the top text for each page.
     * @since 0.8
     */
    public void setTop(@Nullable String top) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            EagerPropertySupport.setEager(parameters.getTop(), top);
        } else {
            this.top = top;
        }
    }

    /**
     * Returns the HTML text to appear in the bottom text for each page.
     * @since 0.8
     */
    @ToBeReplacedByLazyProperty
    @Nullable @Optional @Input
    @BackedByLazyProperty("optionsParameters.bottom")
    public String getBottom() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        return parameters != null ? parameters.getBottom().getOrNull() : bottom;
    }

    /**
     * Sets the HTML text to appear in the bottom text for each page.
     * @since 0.8
     */
    public void setBottom(@Nullable String bottom) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            EagerPropertySupport.setEager(parameters.getBottom(), bottom);
        } else {
            this.bottom = bottom;
        }
    }

    /**
     * Returns the additional parameters passed to the compiler.
     * Each parameter starts with '-'.
     * @since 0.8
     */
    @ToBeReplacedByLazyProperty
    @Nullable @Optional @Input
    @BackedByLazyProperty("optionsParameters.additionalParameters")
    public List<String> getAdditionalParameters() {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters == null) {
            return additionalParameters;
        }
        ListProperty<String> additionalParameters = parameters.getAdditionalParameters();
        return additionalParameters.isPresent() ? EagerPropertySupport.conventionKeepingView(additionalParameters) : null;
    }

    /**
     * Sets the additional parameters passed to the compiler.
     * Each parameter must start with '-'.
     * @since 0.8
     */
    public void setAdditionalParameters(@Nullable List<String> additionalParameters) {
        ScalaDocOptionsParameters parameters = optionsParameters;
        if (parameters != null) {
            EagerPropertySupport.setEager(parameters.getAdditionalParameters(), additionalParameters);
        } else {
            this.additionalParameters = additionalParameters;
        }
    }
}
