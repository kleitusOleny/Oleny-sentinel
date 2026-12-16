plugins {
    java
    id("org.springframework.boot") version "4.1.0"
    id("io.spring.dependency-management") version "1.1.7"
}

group = "com.server.sentinel"
version = "0.0.1-SNAPSHOT"
description = "server-sentinel"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter")
    // Thêm starter-web để hỗ trợ gửi HTTP request
    implementation("org.springframework.boot:spring-boot-starter-web")

    // Thêm các thư viện Docker client
    implementation("com.github.docker-java:docker-java-core:3.3.4")

    implementation("com.github.docker-java:docker-java-transport-zerodep:3.3.4")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
    
    // Discord Bot JDA library
    implementation("net.dv8tion:JDA:5.0.0")

    // RAR archive extraction
    implementation("com.github.junrar:junrar:7.5.5")

    // Java Mail for reading MB Bank emails
    implementation("org.springframework.boot:spring-boot-starter-mail")

    // Spring Data JPA & MySQL Driver
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    runtimeOnly("com.mysql:mysql-connector-j")

    // In-memory Cache (Caffeine)
    implementation("org.springframework.boot:spring-boot-starter-cache")
    implementation("com.github.ben-manes.caffeine:caffeine")
}

tasks.withType<Test> {
    useJUnitPlatform()
}
