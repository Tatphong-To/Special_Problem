# Backend (Spring Boot) — build ด้วย Maven wrapper บน JDK 21 (Lombok ไม่รองรับ JDK 24+) แล้วรันบน JRE 21 ขนาดเล็ก
# build:  docker build -t kinrai-backend ./backend

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -ntp -q dependency:go-offline
COPY src/ src/
# เทสต์รันใน CI (ต้องมี Postgres + ข้อมูล seed) — ที่นี่แค่ package
RUN ./mvnw -B -ntp -q -DskipTests -Djacoco.skip=true package \
 && java -Djarmode=tools -jar target/backend-*.jar extract --layers --launcher --destination /extracted

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app -h /app app
WORKDIR /app
# แยก layer: dependency เปลี่ยนน้อย → pull เฉพาะ layer ของโค้ดเมื่อ deploy ใหม่
COPY --from=build --chown=app:app /extracted/dependencies/ ./
COPY --from=build --chown=app:app /extracted/spring-boot-loader/ ./
COPY --from=build --chown=app:app /extracted/snapshot-dependencies/ ./
COPY --from=build --chown=app:app /extracted/application/ ./
USER app
EXPOSE 8080
# heap ตาม mem_limit ของ container (compose ตั้ง 1.2g → heap ราว 720MB) เหลือที่ให้ metaspace / thread / native
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=60 -XX:+ExitOnOutOfMemoryError -Djava.awt.headless=true"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
