import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.net.Socket;

public class AuctionClient {

    private static final String SERVER_HOST = System.getenv().getOrDefault("SERVER_HOST", "localhost");
    private static final int SERVER_PORT = Integer.parseInt(System.getenv().getOrDefault("SERVER_PORT", "7070"));
    private static final String CLIENT_NAME = System.getenv().getOrDefault("CLIENT_NAME", "");

    private Socket socket;
    private PrintWriter writer;
    private BufferedReader serverReader;
    private BufferedReader consoleReader;
    private volatile boolean running = true;

    public static void main(String[] args) {
        new AuctionClient().start();
    }

    private void start() {
        try {
            String name = CLIENT_NAME;

            consoleReader = new BufferedReader(new InputStreamReader(System.in));

            if (name == null || name.trim().isEmpty()) {
                System.out.print("Numele clientului: ");
                name = consoleReader.readLine();
            }

            if (name == null || name.trim().isEmpty()) {
                System.out.println("Numele nu poate fi gol.");
                return;
            }

            socket = new Socket(SERVER_HOST, SERVER_PORT);
            writer = new PrintWriter(socket.getOutputStream(), true);
            serverReader = new BufferedReader(new InputStreamReader(socket.getInputStream()));

            writer.println("HELLO|" + name.trim());

            Thread readerThread = new Thread(this::readMessagesFromServer);
            readerThread.setDaemon(true);
            readerThread.start();

            readCommandsFromConsole();

        } catch (IOException e) {
            System.out.println("Nu ma pot conecta la server: " + e.getMessage());
        } finally {
            closeConnection();
        }
    }

    private void readMessagesFromServer() {
        try {
            String line;

            while ((line = serverReader.readLine()) != null && running) {
                handleServerMessage(line);
            }
        } catch (IOException e) {
            if (running) {
                System.out.println("\nConexiunea cu serverul s-a inchis.");
            }
        } finally {
            running = false;
        }
    }

    private void handleServerMessage(String line) {
        String[] parts = line.split("\\|", 2);
        String type = parts[0];
        String payload = parts.length > 1 ? parts[1] : "";

        switch (type) {
            case "ACCEPTAT":
                System.out.println("\n" + payload);
                printHelp();
                printPrompt();
                break;

            case "REFUZ":
                System.out.println("\nConectare refuzata: " + payload);
                running = false;
                closeConnection();
                break;

            case "CATALOG":
                printCatalog(payload);
                printPrompt();
                break;

            case "PRODUS_NOU":
                System.out.println("\n[notificare] Produs nou disponibil: " + payload);
                printPrompt();
                break;

            case "OFERTA_NOUA":
                System.out.println("\n[notificare] Oferta noua: " + payload);
                printPrompt();
                break;

            case "LICITATIE_INCHISA":
                System.out.println("\n[notificare] Licitatie inchisa: " + payload);
                printPrompt();
                break;

            case "OK":
                System.out.println("\n[ok] " + payload);
                printPrompt();
                break;

            case "EROARE":
                System.out.println("\n[eroare] " + payload);
                printPrompt();
                break;

            case "INFO":
                System.out.println("\n[info] " + payload);
                printPrompt();
                break;

            default:
                System.out.println("\n[server] " + line);
                printPrompt();
        }
    }

    private void readCommandsFromConsole() throws IOException {
        while (running) {
            String command = consoleReader.readLine();

            if (command == null) {
                break;
            }

            command = command.trim();

            if (command.isEmpty()) {
                printPrompt();
                continue;
            }

            processUserCommand(command);
        }
    }

    private void processUserCommand(String command) {
        String[] parts = command.split("\\s+");
        String action = parts[0].toLowerCase();

        switch (action) {
            case "ajutor":
                printHelp();
                printPrompt();
                break;

            case "catalog":
                sendToServer("CATALOG");
                break;

            case "vinde":
                if (parts.length < 3) {
                    System.out.println("Format corect: vinde <produs> <pret>");
                    printPrompt();
                    return;
                }

                sendToServer("SELL|" + parts[1] + "|" + parts[2]);
                break;

            case "ofera":
                if (parts.length < 3) {
                    System.out.println("Format corect: ofera <produs> <suma>");
                    printPrompt();
                    return;
                }

                sendToServer("OFFER|" + parts[1] + "|" + parts[2]);
                break;

            case "iesire":
                sendToServer("QUIT");
                running = false;
                closeConnection();
                break;

            default:
                System.out.println("Comanda necunoscuta. Scrie 'ajutor' pentru lista comenzilor.");
                printPrompt();
        }
    }

    private void printCatalog(String payload) {
        if ("gol".equals(payload)) {
            System.out.println("\n[notificare] Nu exista produse active momentan.");
            return;
        }

        System.out.println("\nCatalog produse active:");

        String[] products = payload.split("#");

        for (String product : products) {
            System.out.println(" - " + product);
        }
    }

    private void printHelp() {
        System.out.println();
        System.out.println("Comenzi disponibile:");
        System.out.println("  catalog                 afiseaza produsele active");
        System.out.println("  vinde <produs> <pret>   publica un produs nou");
        System.out.println("  ofera <produs> <suma>   plaseaza o oferta");
        System.out.println("  ajutor                  afiseaza comenzile");
        System.out.println("  iesire                  inchide clientul");
        System.out.println();
    }

    private void printPrompt() {
        if (running) {
            System.out.print("licitatie> ");
        }
    }

    private void sendToServer(String message) {
        if (writer != null) {
            writer.println(message);
        }
    }

    private void closeConnection() {
        try {
            if (socket != null && !socket.isClosed()) {
                socket.close();
            }
        } catch (IOException ignored) {
        }
    }
}