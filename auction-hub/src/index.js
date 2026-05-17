const net = require('net');

const PORT = Number(process.env.PORT || 7070);
const HOST = '0.0.0.0';
const AUCTION_SECONDS = Number(process.env.AUCTION_SECONDS || 30);

class AuctionItem {
  constructor(title, ownerName, startPrice) {
    this.title = title;
    this.ownerName = ownerName;
    this.startPrice = startPrice;
    this.bestPrice = startPrice;
    this.bestBidder = null;
    this.participants = new Set();
    this.available = true;
    this.createdAt = Date.now();
    this.endsAt = Date.now() + AUCTION_SECONDS * 1000;
    this.timer = null;
  }

  publicView() {
    return {
      produs: this.title,
      proprietar: this.ownerName,
      pretPornire: this.startPrice,
      pretCurent: this.bestPrice,
      ofertantCurent: this.bestBidder,
      activ: this.available,
      secundeRamase: Math.max(0, Math.ceil((this.endsAt - Date.now()) / 1000))
    };
  }
}

class AuctionHub {
  constructor() {
    this.clients = new Map();
    this.clientNames = new Map();
    this.items = new Map();
  }

  start() {
    const server = net.createServer(socket => this.acceptConnection(socket));

    server.on('error', err => {
      console.error('[SERVER] Eroare la pornire:', err.message);
    });

    server.listen(PORT, HOST, () => {
      console.log('==============================================');
      console.log(` Server licitatii pornit pe ${HOST}:${PORT}`);
      console.log(` Durata unei licitatii: ${AUCTION_SECONDS} secunde`);
      console.log(' Protocol: mesaje text separate prin |');
      console.log('==============================================');
    });
  }

  acceptConnection(socket) {
    socket.setEncoding('utf8');
    socket.buffer = '';

    socket.on('data', chunk => {
      socket.buffer += chunk;

      let lineEnd;
      while ((lineEnd = socket.buffer.indexOf('\n')) >= 0) {
        const rawLine = socket.buffer.slice(0, lineEnd).trim();
        socket.buffer = socket.buffer.slice(lineEnd + 1);

        if (rawLine.length > 0) {
          this.processLine(socket, rawLine);
        }
      }
    });

    socket.on('close', () => this.removeClient(socket));
    socket.on('error', () => this.removeClient(socket));
  }

  processLine(socket, line) {
    const [command, ...parts] = line.split('|').map(x => x.trim());
    const username = this.clientNames.get(socket);

    if (!username) {
      if (command !== 'HELLO') {
        this.reply(socket, 'REFUZ', 'Prima comanda trebuie sa fie HELLO|nume');
        socket.end();
        return;
      }

      this.registerClient(socket, parts.join('|'));
      return;
    }

    switch (command) {
      case 'SELL':
        this.addItem(username, socket, parts);
        break;

      case 'OFFER':
        this.receiveOffer(username, socket, parts);
        break;

      case 'CATALOG':
        this.sendCatalog(socket);
        break;

      case 'QUIT':
        this.reply(socket, 'INFO', 'Conexiune inchisa la cererea clientului.');
        socket.end();
        break;

      default:
        this.reply(socket, 'EROARE', `Comanda necunoscuta: ${command}`);
    }
  }

  registerClient(socket, rawName) {
    const name = String(rawName || '').trim();

    if (!name) {
      this.reply(socket, 'REFUZ', 'Numele nu poate fi gol.');
      socket.end();
      return;
    }

    if (this.clients.has(name)) {
      this.reply(socket, 'REFUZ', `Numele ${name} este deja conectat.`);
      socket.end();
      return;
    }

    this.clients.set(name, socket);
    this.clientNames.set(socket, name);

    console.log(`[CONECTARE] ${name}`);

    this.reply(socket, 'ACCEPTAT', `Bun venit, ${name}.`);
    this.sendCatalog(socket);
  }

  addItem(ownerName, socket, parts) {
    const title = parts[0];
    const price = Number(parts[1]);

    if (!title) {
      this.reply(socket, 'EROARE', 'Lipseste numele produsului. Exemplu: SELL|telefon|100');
      return;
    }

    if (!Number.isFinite(price) || price < 0) {
      this.reply(socket, 'EROARE', 'Pretul de pornire trebuie sa fie un numar pozitiv.');
      return;
    }

    if (this.items.has(title)) {
      this.reply(socket, 'EROARE', `Produsul ${title} exista deja.`);
      return;
    }

    const item = new AuctionItem(title, ownerName, price);
    item.timer = setTimeout(() => this.closeAuction(title), AUCTION_SECONDS * 1000);

    this.items.set(title, item);

    console.log(`[PRODUS] ${ownerName} a publicat ${title}, pret pornire ${price}`);

    this.reply(socket, 'OK', `Produsul ${title} a fost publicat pentru ${AUCTION_SECONDS} secunde.`);
    this.announceAll('PRODUS_NOU', JSON.stringify(item.publicView()), ownerName);
  }

  receiveOffer(bidderName, socket, parts) {
    const title = parts[0];
    const value = Number(parts[1]);

    if (!title) {
      this.reply(socket, 'EROARE', 'Lipseste produsul. Exemplu: OFFER|telefon|150');
      return;
    }

    if (!Number.isFinite(value) || value <= 0) {
      this.reply(socket, 'EROARE', 'Oferta trebuie sa fie un numar mai mare decat zero.');
      return;
    }

    const item = this.items.get(title);

    if (!item) {
      this.reply(socket, 'EROARE', `Produsul ${title} nu exista.`);
      return;
    }

    if (!item.available) {
      this.reply(socket, 'EROARE', `Licitatia pentru ${title} este expirata.`);
      return;
    }

    if (value <= item.bestPrice) {
      this.reply(socket, 'EROARE', `Oferta refuzata. Pretul curent este ${item.bestPrice}.`);
      return;
    }

    const previousParticipants = new Set(item.participants);

    item.bestPrice = value;
    item.bestBidder = bidderName;
    item.participants.add(bidderName);

    console.log(`[OFERTA] ${bidderName} -> ${title}: ${value}`);

    this.reply(socket, 'OK', `Oferta ta pentru ${title}, in valoare de ${value}, a fost acceptata.`);

    const targets = new Set(previousParticipants);
    targets.add(item.ownerName);
    targets.delete(bidderName);

    const payload = JSON.stringify({
      produs: title,
      suma: value,
      ofertant: bidderName,
      secundeRamase: item.publicView().secundeRamase
    });

    this.announceToNames(targets, 'OFERTA_NOUA', payload);
  }

  closeAuction(title) {
    const item = this.items.get(title);

    if (!item || !item.available) {
      return;
    }

    item.available = false;

    console.log(`[EXPIRARE] ${title}, castigator: ${item.bestBidder || 'fara castigator'}`);

    this.announceAll('LICITATIE_INCHISA', JSON.stringify({
      produs: title,
      castigator: item.bestBidder,
      pretFinal: item.bestPrice
    }));
  }

  sendCatalog(socket) {
  const catalog = [...this.items.values()]
    .filter(item => item.available)
    .map(item => item.publicView());

  this.reply(socket, 'CATALOG', JSON.stringify(catalog));
}

  announceAll(kind, payload, exceptName = null) {
    for (const [name, socket] of this.clients.entries()) {
      if (name !== exceptName) {
        this.reply(socket, kind, payload);
      }
    }
  }

  announceToNames(names, kind, payload) {
    for (const name of names) {
      const socket = this.clients.get(name);

      if (socket) {
        this.reply(socket, kind, payload);
      }
    }
  }

  reply(socket, kind, payload) {
    if (!socket.destroyed) {
      socket.write(`${kind}|${payload}\n`);
    }
  }

  removeClient(socket) {
    const name = this.clientNames.get(socket);

    if (!name) {
      return;
    }

    this.clientNames.delete(socket);
    this.clients.delete(name);

    console.log(`[DECONECTARE] ${name}. Produsele lui raman active pana expira.`);
  }
}

new AuctionHub().start();