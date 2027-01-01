#!/bin/sh
# Incident Drill 2 (13.07). Starts the service with its fallback provider, sends steady load for 15 minutes, and
# makes the primary provider hang from minute 5 to minute 10. Work from the dashboards, alerts, traces and logs.
set -e
TOXICS=localhost:8474/proxies/ollama/toxics
curl -s -X DELETE $TOXICS/hang > /dev/null || true
./gradlew -q bootJar
OLLAMA_BASE_URL=http://localhost:21434 OLLAMA_FALLBACK_MODEL=qwen3:8b ASSISTANT_RELEASE=r13.07 \
        java -jar build/libs/order-support-assistant-0.0.1-SNAPSHOT.jar > build/provider-outage.log 2>&1 &
until curl -s localhost:8081/actuator/health | grep -q UP; do sleep 2; done
sleep 20
./gradlew -q run -Pmain=com.tarkev.ordersupport.operations.SteadyLoad --args="drill 5000 15" &
LOAD=$!
sleep 300
curl -s -X POST $TOXICS -d '{"name":"hang","type":"timeout","stream":"downstream","attributes":{"timeout":0}}' > /dev/null
sleep 300
curl -s -X DELETE $TOXICS/hang > /dev/null
wait $LOAD
echo "The service is still running, for the diagnosis: build/provider-outage.log"
