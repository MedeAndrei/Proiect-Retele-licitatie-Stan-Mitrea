FROM eclipse-temurin:21-jdk-alpine

WORKDIR /app

COPY src ./src

RUN javac -d out src/AuctionServer.java

EXPOSE 7070

CMD ["java", "-cp", "out", "AuctionServer"]