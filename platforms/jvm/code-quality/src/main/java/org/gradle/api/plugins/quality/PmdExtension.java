/*
 * Copyright 2011 the original author or authors.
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
package org.gradle.api.plugins.quality;

import org.gradle.api.Incubating;
import org.gradle.api.Project;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.internal.file.UnsetAwareFileCollection;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.resources.TextResource;
import org.gradle.internal.instrumentation.api.annotations.BytecodeUpgrade;
import org.gradle.internal.instrumentation.api.annotations.NotToBeReplacedByLazyProperty;
import org.gradle.internal.instrumentation.api.annotations.ReplacesEagerProperty;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * Configuration options for the PMD plugin.
 *
 * @see PmdPlugin
 * @since 1.0
 */
public abstract class PmdExtension extends CodeQualityExtension {

    private TextResource ruleSetConfig;

    /**
     * Creates a new {@code PmdExtension}.
     *
     * @since 1.0
     */
    @SuppressWarnings("this-escape")
    public PmdExtension(Project project) {
        getConsoleOutput().convention(false);
    }

    /**
     * The built-in rule sets to be used. See the <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_rules_java.html">official list</a> of built-in rule sets.
     *
     * If not configured explicitly, the returned conventional value is "category/java/errorprone.xml", unless {@link #getRuleSetConfig()} returns
     * a non-null value or the return value of {@link #getRuleSetFiles()} is non-empty, in which case the conventional value is an empty list.
     *
     * <pre>
     *     ruleSets = ["category/java/errorprone.xml", "category/java/bestpractices.xml"]
     * </pre>
     * @since 1.0
     */
    @ReplacesEagerProperty(adapter = RuleSetsAdapter.class)
    public abstract ListProperty<String> getRuleSets();

    static class RuleSetsAdapter {
        @BytecodeUpgrade
        static List<String> getRuleSets(PmdExtension self) {
            return self.getRuleSets().get();
        }
    }

    /**
     * The built-in rule sets to be used. See the <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_rules_java.html">official list</a> of built-in rule sets.
     *
     * <pre>
     *     ruleSets = ["category/java/errorprone.xml", "category/java/bestpractices.xml"]
     * </pre>
     * @since 1.0
     */
    public void setRuleSets(List<String> ruleSets) {
        this.getRuleSets().set(ruleSets);
    }

    /**
     * Convenience method for adding rule sets.
     *
     * <pre>
     *     ruleSets "category/java/errorprone.xml", "category/java/bestpractices.xml"
     * </pre>
     *
     * @param ruleSets the rule sets to be added
     * @since 1.0
     */
    public void ruleSets(String... ruleSets) {
        this.getRuleSets().addAll(Arrays.asList(ruleSets));
    }

    /**
     * The maximum number of failures to allow before stopping the build.
     *
     * If {@code ignoreFailures} is set, this is ignored and no limit is enforced.
     *
     * @since 6.4
     */
    public abstract Property<Integer> getMaxFailures();

    /**
     * The rule priority threshold; violations for rules with a lower priority will not be reported. Default value is 5, which means that all violations will be reported.
     *
     * This is equivalent to PMD's Ant task minimumPriority property.
     *
     * See the official documentation for the <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_userdocs_configuring_rules.html">list of priorities</a>.
     *
     * <pre>
     *     rulesMinimumPriority = 3
     * </pre>
     *
     * @since 6.8
     */
    public abstract Property<Integer> getRulesMinimumPriority();

    /**
     * The custom rule set to be used (if any). Replaces {@code ruleSetFiles}, except that it does not currently support multiple rule sets.
     *
     * See the <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_userdocs_making_rulesets.html">official documentation</a> for how to author a rule set.
     *
     * <pre>
     *     ruleSetConfig = resources.text.fromFile("config/pmd/myRuleSet.xml")
     * </pre>
     *
     * @since 2.2
     */
    @Nullable
    @NotToBeReplacedByLazyProperty(because = "TextResource has no lazy replacement")
    public TextResource getRuleSetConfig() {
        return ruleSetConfig;
    }

    /**
     * The custom rule set to be used (if any). Replaces {@code ruleSetFiles}, except that it does not currently support multiple rule sets.
     *
     * See the <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_userdocs_making_rulesets.html">official documentation</a> for how to author a rule set.
     *
     * <pre>
     *     ruleSetConfig = resources.text.fromFile("config/pmd/myRuleSet.xml")
     * </pre>
     *
     * @since 2.2
     */
    public void setRuleSetConfig(@Nullable TextResource ruleSetConfig) {
        this.ruleSetConfig = ruleSetConfig;
    }

    /**
     * The custom rule set files to be used. See the <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_userdocs_making_rulesets.html">official documentation</a> for how to author a rule set file.
     *
     * <pre>
     *     ruleSetFiles = files("config/pmd/myRuleSet.xml")
     * </pre>
     * @since 1.0
     */
    @ReplacesEagerProperty(adapter = RuleSetFilesAdapter.class)
    public abstract ConfigurableFileCollection getRuleSetFiles();

    static class RuleSetFilesAdapter {
        @BytecodeUpgrade
        @Nullable
        static FileCollection getRuleSetFiles(PmdExtension self) {
            return UnsetAwareFileCollection.orNullIfUnset(self.getRuleSetFiles());
        }
    }

    /**
     * The custom rule set files to be used. See the <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_userdocs_making_rulesets.html">official documentation</a> for how to author a rule set file.
     * This adds to the default rule sets defined by {@link #getRuleSets()}.
     *
     * <pre>
     *     ruleSetFiles = files("config/pmd/myRuleSets.xml")
     * </pre>
     * @since 1.0
     */
    public void setRuleSetFiles(FileCollection ruleSetFiles) {
        if (ruleSetFiles == null) {
            getRuleSetFiles().setFrom();
        } else {
            getRuleSetFiles().setFrom(ruleSetFiles);
        }
    }

    /**
     * Convenience method for adding rule set files.
     *
     * <pre>
     *     ruleSetFiles "config/pmd/myRuleSet.xml"
     * </pre>
     *
     * @param ruleSetFiles the rule set files to be added
     * @since 1.0
     */
    public void ruleSetFiles(@Nullable Object... ruleSetFiles) {
        getRuleSetFiles().from(ruleSetFiles);
    }

    /**
     * Whether or not to write PMD results to {@code System.out}.
     * @since 2.1
     */
    @ReplacesEagerProperty(originalType = boolean.class)
    public abstract Property<Boolean> getConsoleOutput();

    /**
     * Same as {@link #getConsoleOutput()}. Kept so that Kotlin {@code isConsoleOutput = true} keeps working.
     *
     * @since 10.0.0
     */
    @Incubating
    public Property<Boolean> getIsConsoleOutput() {
        return getConsoleOutput();
    }

    /**
     * Whether or not to write PMD results to {@code System.out}.
     * @since 2.1
     */
    public void setConsoleOutput(boolean consoleOutput) {
        getConsoleOutput().set(consoleOutput);
    }

    /**
     * Controls whether to use incremental analysis or not.
     *
     * This is only supported for PMD 6.0.0 or better. See <a href="https://docs.pmd-code.org/pmd-doc-7.29.0/pmd_userdocs_incremental_analysis.html">official documentation</a> for more details.
     *
     * @since 5.6
     */
    public abstract Property<Boolean> getIncrementalAnalysis();

    /**
     * The number of threads used by PMD.
     *
     * @since 7.5
     */
    public abstract Property<Integer> getThreads();
}
