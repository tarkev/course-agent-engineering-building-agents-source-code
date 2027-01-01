#!/bin/sh
# Incident drill 12.06. Run it, send traffic, and work from the dashboards, alerts, traces and logs only.
set -e
rm -rf build/drill-2 && mkdir -p build/drill-2 && cp -R policies build/drill-2/
sed -i.orig 's/within 30 days of delivery/within 21 days of delivery/' build/drill-2/policies/returns.md
sed -i.orig 's/5 business days after its expected/3 business days after its expected/' \
        build/drill-2/policies/delivery-problems.md
rm build/drill-2/policies/*.orig
POLICY_DIRECTORY=build/drill-2/policies ASSISTANT_RELEASE=r12.06 ./gradlew bootRun
