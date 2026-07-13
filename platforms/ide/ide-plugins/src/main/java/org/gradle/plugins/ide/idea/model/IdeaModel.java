/*
 * Copyright 2023 the original author or authors.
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
package org.gradle.plugins.ide.idea.model;

import groovy.lang.Closure;
import groovy.lang.DelegatesTo;
import groovy.transform.stc.ClosureParams;
import groovy.transform.stc.SimpleType;
import org.gradle.api.Action;

import static org.gradle.util.internal.ConfigureUtil.configure;

// TODO(eclipse/idea): this branch also removes public API that was never deprecated because it became unreachable with
//  the file generation removal; it must be deprecated in Gradle 9.x before this ships: IdeaModel.targetVersion,
//  IdeaModel.pathVariables, IdeaModule.pathVariables, IdeaProject.projectLibraries and the types ProjectLibrary,
//  Module, Project, Workspace (idea XML) and Jdt, Facet, WtpFacet, WtpComponent, WbDependentModule (eclipse XML)
/**
 * DSL-friendly model of the IDEA project information.
 * First point of entry when it comes to customizing the IDEA generation.
 * <p>
 * See the examples in docs for {@link IdeaModule} or {@link IdeaProject}.
 * @since 1.0
 */
public abstract class IdeaModel {

    private IdeaModule module;
    private IdeaProject project;

    /**
     * Configures IDEA module information. <p> For examples see docs for {@link IdeaModule}.
     * @since 1.0
     */
    public IdeaModule getModule() {
        return module;
    }

    /**
     * Sets the module.
     *
     * @since 1.0
     */
    public void setModule(IdeaModule module) {
        this.module = module;
    }

    /**
     * Configures IDEA project information. <p> For examples see docs for {@link IdeaProject}.
     * @since 1.0
     */
    public IdeaProject getProject() {
        return project;
    }

    /**
     * Sets the project.
     *
     * @since 1.0
     */
    public void setProject(IdeaProject project) {
        this.project = project;
    }

    /**
     * Configures IDEA module information. <p> For examples see docs for {@link IdeaModule}.
     * @since 1.0
     */
    public void module(@DelegatesTo(IdeaModule.class)
                       @ClosureParams(value = SimpleType.class, options = "org.gradle.plugins.ide.idea.model.IdeaModule")
                       @SuppressWarnings("rawtypes") Closure closure) {
        configure(closure, getModule());
    }

    /**
     * Configures IDEA module information. <p> For examples see docs for {@link IdeaModule}.
     * @since 3.5
     */
    public void module(Action<? super IdeaModule> action) {
        action.execute(getModule());
    }

    /**
     * Configures IDEA project information. <p> For examples see docs for {@link IdeaProject}.
     * @since 1.0
     */
    public void project(@SuppressWarnings("rawtypes") @DelegatesTo(IdeaProject.class) Closure closure) {
        configure(closure, getProject());
    }

    /**
     * Configures IDEA project information. <p> For examples see docs for {@link IdeaProject}.
     * @since 3.5
     */
    public void project(Action<? super IdeaProject> action) {
        action.execute(getProject());
    }

}
