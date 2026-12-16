#!/bin/bash
#
# Copyright 2026 the original author or authors.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#      http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.

set -uo pipefail

shopt -s nullglob
dumps=("${GRADLE_USER_HOME:-${HOME}/.gradle}"/daemon/*/java_pid*.hprof)
if (( ${#dumps[@]} > 0 )); then
  mkdir -p build/daemon-heapdumps
  for dump in "${dumps[@]}"; do
    echo "Moving daemon heap dump ${dump} to build/daemon-heapdumps"
    mv "${dump}" build/daemon-heapdumps/ || echo "Failed to move ${dump}"
  done
fi
