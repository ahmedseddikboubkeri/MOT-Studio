package mot;

/** Point d'entrée qui n'étend pas Application : évite l'erreur « JavaFX runtime components are missing ». */
public class Launcher {
    public static void main(String[] args) {
        App.main(args);
    }
}
