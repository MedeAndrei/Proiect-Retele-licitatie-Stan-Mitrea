FROM eclipse-temurin:21-jdk-alpine

WORKDIR /app

COPY src ./src

RUN javac -d out src/AuctionClient.java

CMD ["java", "-cp", "out", "AuctionClient"]