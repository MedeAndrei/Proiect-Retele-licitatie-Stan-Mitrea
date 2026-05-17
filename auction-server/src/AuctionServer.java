import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class AuctionServer {

    private static final int PORT = Integer.parseInt(System.getenv().getOrDefault("PORT", "7070"));
    private static final int AUCTION_SECONDS = Integer.parseInt(System.getenv().getOrDefault("AUCTION_SECONDS", "30"));

    private final Map<String, ClientConnection> connectedClients = new ConcurrentHashMap<>();
    private final Map<String, AuctionProduct> products = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4);

    public static void main(String[] args) {
        new AuctionServer().start();
    }

    private void start() {
        System.out.println("==============================================");
        System.out.println(" Server Java pentru licitatii pornit pe portul " + PORT);
        System.out.println(" Durata unei licitatii: " + AUCTION_SECONDS + " secunde");
        System.out.println(" Protocol text: COMANDA|valoare1|valoare2");
        System.out.println("==============================================");

        try (ServerSocket serverSocket = new ServerSocket(PORT)) {
            while (true) {
                Socket socket = serverSocket.accept();
                Thread clientThread = new Thread(new ClientWorker(socket));
                clientThread.start();
            }
        } catch (IOException e) {
            System.out.println("[SERVER] Eroare la pornirea serverului: " + e.getMessage());
        }
    }

    private class ClientWorker implements Runnable {
        private final Socket socket;
        private ClientConnection client;

        public ClientWorker(Socket socket) {
            this.socket = socket;
        }

        @Override
        public void run() {
            try (
                    BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream()));
                    PrintWriter writer = new PrintWriter(socket.getOutputStream(), true)
            ) {
                String firstLine = reader.readLine();

                if (firstLine == null || !firstLine.startsWith("HELLO|")) {
                    writer.println("REFUZ|Prima comanda trebuie sa fie HELLO|nume");
                    return;
                }

                String clientName = firstLine.substring("HELLO|".length()).trim();

                if (!registerClient(clientName, writer)) {
                    return;
                }

                String line;
                while ((line = reader.readLine()) != null) {
                    handleCommand(clientName, line.trim());
                }

            } catch (IOException e) {
                // Clientul s-a deconectat sau conexiunea s-a inchis.
            } finally {
                if (client != null) {
                    disconnectClient(client.name);
                }

                try {
                    socket.close();
                } catch (IOException ignored) {
                }
            }
        }

        private boolean registerClient(String clientName, PrintWriter writer) {
            if (clientName.isEmpty()) {
                writer.println("REFUZ|Numele clientului nu poate fi gol.");
                return false;
            }

            ClientConnection newClient = new ClientConnection(clientName, writer);

            ClientConnection existingClient = connectedClients.putIfAbsent(clientName, newClient);

            if (existingClient != null) {
                writer.println("REFUZ|Numele " + clientName + " este deja folosit.");
                return false;
            }

            this.client = newClient;

            System.out.println("[CONECTARE] " + clientName);

            sendToClient(clientName, "ACCEPTAT|Bun venit, " + clientName + ".");
            sendCatalog(clientName);

            return true;
        }
    }

    private void handleCommand(String clientName, String line) {
        if (line.isEmpty()) {
            return;
        }

        String[] parts = line.split("\\|");
        String command = parts[0];

        switch (command) {
            case "SELL":
                handleSell(clientName, parts);
                break;

            case "OFFER":
                handleOffer(clientName, parts);
                break;

            case "CATALOG":
                sendCatalog(clientName);
                break;

            case "QUIT":
                sendToClient(clientName, "INFO|Conexiune inchisa la cererea clientului.");
                disconnectClient(clientName);
                break;

            default:
                sendToClient(clientName, "EROARE|Comanda necunoscuta: " + command);
        }
    }

    private void handleSell(String ownerName, String[] parts) {
        if (parts.length < 3) {
            sendToClient(ownerName, "EROARE|Format gresit. Exemplu: SELL|telefon|100");
            return;
        }

        String productName = parts[1].trim();
        double startPrice;

        try {
            startPrice = Double.parseDouble(parts[2].trim());
        } catch (NumberFormatException e) {
            sendToClient(ownerName, "EROARE|Pretul de pornire trebuie sa fie numeric.");
            return;
        }

        if (productName.isEmpty()) {
            sendToClient(ownerName, "EROARE|Numele produsului nu poate fi gol.");
            return;
        }

        if (startPrice < 0) {
            sendToClient(ownerName, "EROARE|Pretul de pornire trebuie sa fie pozitiv.");
            return;
        }

        AuctionProduct product = new AuctionProduct(productName, ownerName, startPrice);

        AuctionProduct existingProduct = products.putIfAbsent(productName, product);

        if (existingProduct != null) {
            sendToClient(ownerName, "EROARE|Produsul " + productName + " exista deja.");
            return;
        }

        System.out.println("[PRODUS] " + ownerName + " a publicat " + productName + ", pret pornire " + formatPrice(startPrice));

        sendToClient(ownerName, "OK|Produsul " + productName + " a fost publicat pentru " + AUCTION_SECONDS + " secunde.");

        broadcast("PRODUS_NOU|" + product.toProtocolText());

        scheduler.schedule(() -> expireProduct(productName), AUCTION_SECONDS, TimeUnit.SECONDS);
    }

    private void handleOffer(String bidderName, String[] parts) {
        if (parts.length < 3) {
            sendToClient(bidderName, "EROARE|Format gresit. Exemplu: OFFER|telefon|150");
            return;
        }

        String productName = parts[1].trim();
        double offeredValue;

        try {
            offeredValue = Double.parseDouble(parts[2].trim());
        } catch (NumberFormatException e) {
            sendToClient(bidderName, "EROARE|Oferta trebuie sa fie numerica.");
            return;
        }

        if (offeredValue <= 0) {
            sendToClient(bidderName, "EROARE|Oferta trebuie sa fie mai mare decat zero.");
            return;
        }

        AuctionProduct product = products.get(productName);

        if (product == null) {
            sendToClient(bidderName, "EROARE|Produsul " + productName + " nu exista.");
            return;
        }

        Set<String> peopleToNotify;

        synchronized (product) {
            if (!product.active) {
                sendToClient(bidderName, "EROARE|Licitatia pentru " + productName + " este expirata.");
                return;
            }

            if (offeredValue <= product.currentMaxPrice) {
                sendToClient(bidderName, "EROARE|Oferta refuzata. Pretul curent este " + formatPrice(product.currentMaxPrice) + ".");
                return;
            }

            peopleToNotify = new HashSet<>(product.bidders);
            peopleToNotify.add(product.ownerName);
            peopleToNotify.remove(bidderName);

            product.currentMaxPrice = offeredValue;
            product.currentWinner = bidderName;
            product.bidders.add(bidderName);
        }

        System.out.println("[OFERTA] " + bidderName + " -> " + productName + ": " + formatPrice(offeredValue));

        sendToClient(bidderName, "OK|Oferta ta pentru " + productName + " a fost acceptata.");

        String notification = "OFERTA_NOUA|Produs=" + productName
                + ";Ofertant=" + bidderName
                + ";Suma=" + formatPrice(offeredValue);

        for (String name : peopleToNotify) {
            sendToClient(name, notification);
        }
    }

    private void expireProduct(String productName) {
        AuctionProduct product = products.get(productName);

        if (product == null) {
            return;
        }

        synchronized (product) {
            if (!product.active) {
                return;
            }

            product.active = false;
        }

        String winner = product.currentWinner == null ? "fara castigator" : product.currentWinner;

        System.out.println("[EXPIRARE] " + productName + ", castigator: " + winner);

        broadcast("LICITATIE_INCHISA|Produs=" + productName
                + ";Castigator=" + winner
                + ";PretFinal=" + formatPrice(product.currentMaxPrice));
    }

    private void sendCatalog(String clientName) {
        List<String> activeProducts = new ArrayList<>();

        for (AuctionProduct product : products.values()) {
            synchronized (product) {
                if (product.active) {
                    activeProducts.add(product.toProtocolText());
                }
            }
        }

        if (activeProducts.isEmpty()) {
            sendToClient(clientName, "CATALOG|gol");
        } else {
            sendToClient(clientName, "CATALOG|" + String.join("#", activeProducts));
        }
    }

    private void sendToClient(String clientName, String message) {
        ClientConnection client = connectedClients.get(clientName);

        if (client != null) {
            client.send(message);
        }
    }

    private void broadcast(String message) {
        for (ClientConnection client : connectedClients.values()) {
            client.send(message);
        }
    }

    private void disconnectClient(String clientName) {
        ClientConnection removed = connectedClients.remove(clientName);

        if (removed != null) {
            System.out.println("[DECONECTARE] " + clientName + ". Produsele lui raman active pana expira.");
        }
    }

    private String formatPrice(double price) {
        if (price == Math.floor(price)) {
            return String.valueOf((long) price);
        }

        return String.valueOf(price);
    }

    private static class ClientConnection {
        private final String name;
        private final PrintWriter writer;

        public ClientConnection(String name, PrintWriter writer) {
            this.name = name;
            this.writer = writer;
        }

        public synchronized void send(String message) {
            writer.println(message);
        }
    }

    private class AuctionProduct {
        private final String name;
        private final String ownerName;
        private final double startPrice;
        private double currentMaxPrice;
        private String currentWinner;
        private final Set<String> bidders;
        private boolean active;

        public AuctionProduct(String name, String ownerName, double startPrice) {
            this.name = name;
            this.ownerName = ownerName;
            this.startPrice = startPrice;
            this.currentMaxPrice = startPrice;
            this.currentWinner = null;
            this.bidders = Collections.synchronizedSet(new HashSet<>());
            this.active = true;
        }

        public String toProtocolText() {
            return "Produs=" + name
                    + ";Proprietar=" + ownerName
                    + ";PretPornire=" + formatPrice(startPrice)
                    + ";PretCurent=" + formatPrice(currentMaxPrice)
                    + ";Activ=" + active;
        }
    }
}