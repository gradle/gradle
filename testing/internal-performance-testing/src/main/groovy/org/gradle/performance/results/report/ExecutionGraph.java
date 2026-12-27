/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.performance.results.report;

import com.google.common.collect.ImmutableMap;
import groovy.json.JsonOutput;

import java.util.Arrays;
import java.util.List;

public class ExecutionGraph {
    // Execution 1,2,3, starting from 1
    int index;
    String title;
    List<Line> data;

    public ExecutionGraph(int index, Line... lines) {
        this.index = index;
        this.title = "Execution " + index + " (ms)";
        this.data = Arrays.asList(lines);
    }

    void render(HtmlPageGenerator.MetricsHtml html) {
        String id = "execution" + index;
        html.h3().text(title).end();
        html.div().id(id).classAttr("chart").end();
        html.div().id(id + "Legend").end();
        String options = JsonOutput.toJson(ImmutableMap.of("chartId", id, "series", data, "label", "execution " + index, "unit", "ms"));
        html.script().raw("performanceTests.renderGraph(" + options + ")").end();
    }
}
