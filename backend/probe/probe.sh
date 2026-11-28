#!/bin/sh
# /usr/local/bin/probe: health check of the running backend (see probe/Probe.java).
# A tiny JVM: no JIT tiers, no CDS writes, no perf data on the read-only filesystem.
exec java -XX:TieredStopAtLevel=1 -XX:+UseSerialGC -XX:-UsePerfData -Xss512k -Xmx32m -cp /opt/probe Probe "$@"
