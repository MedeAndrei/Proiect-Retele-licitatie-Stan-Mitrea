# Proiect Retele de Calculatoare - Licitatie

Aplicatia implementeaza un sistem distribuit de tip client-server pentru organizarea de licitatii. Serverul gestioneaza clientii conectati, produsele publicate, ofertele curente si expirarea automata a licitatiilor. Clientii interactioneaza cu serverul printr-o consola simpla.

## Tehnologii folosite

- Node.js
- TCP sockets prin modulul `net`
- Docker
- Docker Compose
- protocol text propriu

Nu se foloseste baza de date. Informatiile sunt pastrate in memoria serverului pe durata rularii.

## Structura proiectului

.
├── auction-hub
│   ├── src
│   │   └── index.js
│   ├── Dockerfile
│   └── package.json
├── bid-console
│   ├── src
│   │   └── index.js
│   ├── Dockerfile
│   └── package.json
├── docker-compose.yml
├── README.md
└── .gitignore