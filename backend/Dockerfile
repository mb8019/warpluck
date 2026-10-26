# 빌드: 의존성 레이어를 소스보다 먼저 받아서 소스만 바뀌면 캐시를 재사용한다
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
# Windows에서 받은 소스는 줄바꿈이 CRLF일 수 있어서 LF로 바꾸고 실행 권한을 준다
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew
RUN ./gradlew dependencies --no-daemon -q > /dev/null
COPY src src
# 실행 jar를 의존성 폴더(lib)와 앱 jar로 푼다. lib의 jar는 시각이 1980년으로 고정돼 있어서 폴더 시각도 맞추면
# 의존성이 그대로인 업데이트에서 lib 층이 바이트까지 같아진다 (서버는 바뀐 층만 받는다)
RUN ./gradlew bootJar --no-daemon -q \
    && java -Djarmode=tools -jar build/libs/app.jar extract --destination build/extracted \
    && touch -d '1980-02-01 00:00:00' build/extracted/lib

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl && rm -rf /var/lib/apt/lists/* && useradd --system --uid 1001 app
WORKDIR /app
COPY --from=build /app/build/extracted/lib lib
COPY --from=build /app/build/extracted/app.jar app.jar
# CDS: 한 번 띄워(기본 H2, 설정만 끝나면 바로 종료) 읽은 클래스를 저장해 두고 시작할 때 쓴다. 시작 시간이 약 절반으로 준다.
# 같은 JVM으로 만들어야 해서 실행 이미지 안에서 만든다
RUN java -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -jar app.jar > /dev/null
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-XX:SharedArchiveFile=app.jsa", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
