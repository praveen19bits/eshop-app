FROM eclipse-temurin:21-jre
ARG JMETER_VERSION=5.6.3
# Provides the Stepping Thread Group used by the test plan.
ARG CASUTG_VERSION=3.1.1
ARG CMN_VERSION=0.9
RUN set -eu; \
    cd /tmp; \
    url="https://archive.apache.org/dist/jmeter/binaries/apache-jmeter-${JMETER_VERSION}.tgz"; \
    curl -fsSL -O "$url"; \
    curl -fsSL -O "$url.sha512"; \
    sha512sum -c "apache-jmeter-${JMETER_VERSION}.tgz.sha512"; \
    mkdir /opt/jmeter; \
    tar -xzf "apache-jmeter-${JMETER_VERSION}.tgz" -C /opt/jmeter --strip-components=1; \
    rm apache-jmeter-*; \
    maven="https://repo1.maven.org/maven2/kg/apc"; \
    curl -fsSL -o /opt/jmeter/lib/ext/jmeter-plugins-casutg.jar "$maven/jmeter-plugins-casutg/${CASUTG_VERSION}/jmeter-plugins-casutg-${CASUTG_VERSION}.jar"; \
    curl -fsSL -o /opt/jmeter/lib/jmeter-plugins-cmn-jmeter.jar "$maven/jmeter-plugins-cmn-jmeter/${CMN_VERSION}/jmeter-plugins-cmn-jmeter-${CMN_VERSION}.jar"
WORKDIR /results
ENTRYPOINT ["sh", "/plans/run.sh"]
