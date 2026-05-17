# Proiect Retele de Calculatoare - Licitatie

Aplicatia implementeaza un sistem distribuit de tip client-server pentru organizarea de licitatii.

Proiectul este realizat in Java si foloseste socket-uri TCP. Serverul ruleaza in Docker si accepta mai multi clienti conectati simultan. Clientii folosesc o consola simpla pentru publicarea produselor si plasarea ofertelor.

## Tehnologii folosite

- Java
- ServerSocket
- Socket
- Thread-uri pentru clienti
- Docker
- Docker Compose
- protocol text propriu

## Structura proiectului

.
├── auction-server
│   ├── src
│   │   └── AuctionServer.java
│   └── Dockerfile
├── auction-client
│   ├── src
│   │   └── AuctionClient.java
│   └── Dockerfile
├── docker-compose.yml
├── README.md
└── .gitignore