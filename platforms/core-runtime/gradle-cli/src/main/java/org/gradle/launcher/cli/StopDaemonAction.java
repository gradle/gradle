/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.launcher.cli;

import org.gradle.initialization.DefaultBuildCancellationToken;
import org.gradle.launcher.daemon.client.DaemonStopClient;

public class StopDaemonAction implements Runnable {
    private final DaemonStopClient client;

    public StopDaemonAction(DaemonStopClient client) {
        this.client = client;
    }

    @Override
    public void run() {
        // Failures are already reported by the stop client's logging, and `gradle --stop` does not fail on them.
        client.stop(new DefaultBuildCancellationToken());
    }
}
