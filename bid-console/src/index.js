const net = require('net');
const readline = require('readline');

const HOST = process.env.SERVER_HOST || process.argv[2] || 'localhost';
const PORT = Number(process.env.SERVER_PORT || process.argv[3] || 7070);
const NAME_FROM_ENV = process.env.CLIENT_NAME || process.argv[4] || '';

class ConsoleBidder {
  constructor(host, port) {
    this.host = host;
    this.port = port;
    this.socket = null;
    this.name = '';
    this.catalog = new Map();
    this.rl = null;
    this.connected = false;
  }

  async start() {
    this.name = NAME_FROM_ENV || await this.askName();

    if (!this.name.trim()) {
      console.log('Numele nu poate fi gol.');
      process.exit(1);
    }

    this.socket = net.createConnection({ host: this.host, port: this.port }, () => {
      this.send(`HELLO|${this.name.trim()}`);
    });

    this.socket.setEncoding('utf8');
    this.socket.buffer = '';

    this.socket.on('data', chunk => this.readFromServer(chunk));

    this.socket.on('error', err => {
      console.log(`Nu ma pot conecta la server: ${err.message}`);
      process.exit(1);
    });

    this.socket.on('close', () => {
      if (this.connected) {
        console.log('\nConexiunea cu serverul s-a inchis.');
      }

      process.exit(0);
    });
  }

  askName() {
    const temporary = readline.createInterface({
      input: process.stdin,
      output: process.stdout
    });

    return new Promise(resolve => {
      temporary.question('Numele clientului: ', answer => {
        temporary.close();
        resolve(answer);
      });
    });
  }

  readFromServer(chunk) {
    this.socket.buffer += chunk;

    let lineEnd;
    while ((lineEnd = this.socket.buffer.indexOf('\n')) >= 0) {
      const line = this.socket.buffer.slice(0, lineEnd).trim();
      this.socket.buffer = this.socket.buffer.slice(lineEnd + 1);

      if (line) {
        this.handleServerLine(line);
      }
    }
  }

  handleServerLine(line) {
    const separator = line.indexOf('|');
    const kind = separator >= 0 ? line.slice(0, separator) : line;
    const payload = separator >= 0 ? line.slice(separator + 1) : '';

    switch (kind) {
      case 'ACCEPTAT':
        this.connected = true;
        console.log(`\n${payload}`);
        this.openPrompt();
        break;

      case 'REFUZ':
        console.log(`Conectare refuzata: ${payload}`);
        this.socket.end();
        break;

      case 'CATALOG':
        this.loadCatalog(payload);
        break;

      case 'PRODUS_NOU':
        this.onProduct(payload);
        break;

      case 'OFERTA_NOUA':
        this.onOffer(payload);
        break;

      case 'LICITATIE_INCHISA':
        this.onClosed(payload);
        break;

      case 'OK':
        this.printNotice(`OK: ${payload}`);
        break;

      case 'EROARE':
        this.printNotice(`EROARE: ${payload}`);
        break;

      case 'INFO':
        this.printNotice(payload);
        break;

      default:
        this.printNotice(`Mesaj necunoscut de la server: ${line}`);
    }
  }

  openPrompt() {
    this.rl = readline.createInterface({
      input: process.stdin,
      output: process.stdout,
      prompt: 'licitatie> '
    });

    this.showHelp();
    this.rl.prompt();

    this.rl.on('line', line => {
      this.handleCommand(line.trim());
      this.rl.prompt();
    });
  }

  handleCommand(line) {
    if (!line) {
      return;
    }

    const parts = line.split(/\s+/);
    const command = parts[0].toLowerCase();

    if (command === 'ajutor') {
      this.showHelp();
    } else if (command === 'catalog') {
      this.send('CATALOG');
    } else if (command === 'vinde') {
      this.commandSell(parts);
    } else if (command === 'ofera') {
      this.commandOffer(parts);
    } else if (command === 'iesire') {
      this.send('QUIT');
      this.socket.end();
    } else {
      console.log('Comanda necunoscuta. Scrie: ajutor');
    }
  }

  commandSell(parts) {
    if (parts.length < 3) {
      console.log('Exemplu corect: vinde telefon 100');
      return;
    }

    const product = parts[1];
    const price = Number(parts[2]);

    if (!Number.isFinite(price)) {
      console.log('Pretul trebuie sa fie numeric.');
      return;
    }

    this.send(`SELL|${product}|${price}`);
  }

  commandOffer(parts) {
    if (parts.length < 3) {
      console.log('Exemplu corect: ofera telefon 150');
      return;
    }

    const product = parts[1];
    const amount = Number(parts[2]);

    if (!Number.isFinite(amount)) {
      console.log('Suma trebuie sa fie numerica.');
      return;
    }

    this.send(`OFFER|${product}|${amount}`);
  }

  loadCatalog(payload) {
    let list = [];

    try {
      list = JSON.parse(payload);
    } catch {
      this.printNotice('Catalog primit intr-un format invalid.');
      return;
    }

    this.catalog.clear();
    list.forEach(item => this.catalog.set(item.produs, item));

    if (list.length === 0) {
      this.printNotice('Nu exista produse inregistrate momentan.');
      return;
    }

    console.log('\nProduse cunoscute:');
    list.forEach(item => this.printItem(item));
  }

  onProduct(payload) {
    const item = this.safeJson(payload);

    if (!item) {
      return;
    }

    this.catalog.set(item.produs, item);

    this.printNotice(
      `Produs nou: ${item.produs}, vanzator ${item.proprietar}, pret pornire ${item.pretPornire}, curent ${item.pretCurent}.`
    );
  }

  onOffer(payload) {
    const data = this.safeJson(payload);

    if (!data) {
      return;
    }

    const item = this.catalog.get(data.produs);

    if (item) {
      item.pretCurent = data.suma;
      item.ofertantCurent = data.ofertant;
    }

    this.printNotice(
      `Oferta noua pentru ${data.produs}: ${data.ofertant} a oferit ${data.suma}.`
    );
  }

  onClosed(payload) {
    const data = this.safeJson(payload);

    if (!data) {
      return;
    }

    const item = this.catalog.get(data.produs);

    if (item) {
      item.activ = false;
      item.pretCurent = data.pretFinal;
    }

    const winner = data.castigator || 'nu exista castigator';

    this.printNotice(
      `Licitatia pentru ${data.produs} s-a incheiat. Castigator: ${winner}. Pret final: ${data.pretFinal}.`
    );
  }

  safeJson(payload) {
    try {
      return JSON.parse(payload);
    } catch {
      this.printNotice('Am primit date invalide de la server.');
      return null;
    }
  }

  printItem(item) {
    const status = item.activ ? 'activa' : 'inchisa';

    console.log(
      `- ${item.produs} | ${status} | proprietar: ${item.proprietar} | pornire: ${item.pretPornire} | curent: ${item.pretCurent} | ramase: ${item.secundeRamase}s`
    );
  }

  printNotice(text) {
    console.log(`\n[notificare] ${text}`);

    if (this.rl) {
      this.rl.prompt(true);
    }
  }

  showHelp() {
    console.log('\nComenzi disponibile:');
    console.log('  catalog                 afiseaza produsele cunoscute');
    console.log('  vinde <produs> <pret>   publica un produs nou');
    console.log('  ofera <produs> <suma>   plaseaza o oferta');
    console.log('  ajutor                  afiseaza comenzile');
    console.log('  iesire                  inchide clientul\n');
  }

  send(text) {
    if (this.socket && !this.socket.destroyed) {
      this.socket.write(`${text}\n`);
    }
  }
}

new ConsoleBidder(HOST, PORT).start();