package mot;

import javafx.scene.Node;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;

/**
 * Icônes vectorielles SVG légères et nettes pour la barre d'outils et les menus.
 */
public final class Icons {

    private Icons() {}

    public static Node svg(String pathData, double scale) {
        SVGPath p = new SVGPath();
        p.setContent(pathData);
        p.getStyleClass().add("icon-svg");
        p.setScaleX(scale);
        p.setScaleY(scale);
        return p;
    }

    public static Node svgColor(String pathData, String hexColor, double scale) {
        SVGPath p = new SVGPath();
        p.setContent(pathData);
        p.setFill(Color.web(hexColor));
        p.setScaleX(scale);
        p.setScaleY(scale);
        return p;
    }

    // --- Outils MOT ---
    public static Node select()    { return svg("M4 2 L4 14 L7.5 10.5 L10 15.5 L11.8 14.6 L9.3 9.7 L13.5 9.7 Z", 0.9); }
    public static Node concept()   { return svg("M2 4 C2 2.9 2.9 2 4 2 L12 2 C13.1 2 14 2.9 14 4 L14 12 C14 13.1 13.1 14 12 14 L4 14 C2.9 14 2 13.1 2 12 Z M3.8 4 L3.8 12 L12.2 12 L12.2 4 Z", 0.9); }
    public static Node procedure() { return svg("M8 3 C4.1 3 1.5 5.2 1.5 8 C1.5 10.8 4.1 13 8 13 C11.9 13 14.5 10.8 14.5 8 C14.5 5.2 11.9 3 8 3 Z M8 4.8 C10.8 4.8 12.7 6.2 12.7 8 C12.7 9.8 10.8 11.2 8 11.2 C5.2 11.2 3.3 9.8 3.3 8 C3.3 6.2 5.2 4.8 8 4.8 Z", 0.9); }
    public static Node principle() { return svg("M4.5 2 L11.5 2 L15 8 L11.5 14 L4.5 14 L1 8 Z M5.5 3.8 L3 8 L5.5 12.2 L10.5 12.2 L13 8 L10.5 3.8 Z", 0.9); }
    public static Node factual()   { return svg("M2 3 L6 3 L6 4.8 L2 4.8 Z M8 3 L14 3 L14 4.8 L8 4.8 Z M2 7.2 L14 7.2 L14 8.8 L2 8.8 Z M2 11.2 L8 11.2 L8 13 L2 13 Z M10 11.2 L14 11.2 L14 13 L10 13 Z", 0.9); }
    public static Node link()      { return svg("M2 12.5 L11.5 3 L8 3 L8 1.5 L14.5 1.5 L14.5 8 L13 8 L13 4.5 L3.5 14 Z", 0.9); }

    // --- Édition & Vue ---
    public static Node undo()      { return svg("M6.5 4 L2 8 L6.5 12 L6.5 9.2 C10 9.2 12.2 10.4 13.5 13 C13 9.2 10.5 6.8 6.5 6.8 Z", 0.95); }
    public static Node redo()      { return svg("M9.5 4 L14 8 L9.5 12 L9.5 9.2 C6 9.2 3.8 10.4 2.5 13 C3 9.2 5.5 6.8 9.5 6.8 Z", 0.95); }
    public static Node zoomOut()   { return svg("M3 7.2 L13 7.2 L13 8.8 L3 8.8 Z", 0.9); }
    public static Node zoomIn()    { return svg("M7.2 3 L8.8 3 L8.8 7.2 L13 7.2 L13 8.8 L8.8 8.8 L8.8 13 L7.2 13 L7.2 8.8 L3 8.8 L3 7.2 L7.2 7.2 Z", 0.9); }
    public static Node fit()       { return svg("M2 6 L2 2 L6 2 L6 3.6 L3.6 3.6 L3.6 6 Z M10 2 L14 2 L14 6 L12.4 6 L12.4 3.6 L10 3.6 Z M2 10 L3.6 10 L3.6 12.4 L6 12.4 L6 14 L2 14 Z M12.4 10 L14 10 L14 14 L10 14 L10 12.4 L12.4 12.4 Z", 0.9); }
    public static Node grid()      { return svg("M2 2 L5 2 L5 5 L2 5 Z M6.5 2 L9.5 2 L9.5 5 L6.5 5 Z M11 2 L14 2 L14 5 L11 5 Z M2 6.5 L5 6.5 L5 9.5 L2 9.5 Z M6.5 6.5 L9.5 6.5 L9.5 9.5 L6.5 9.5 Z M11 6.5 L14 6.5 L14 9.5 L11 9.5 Z M2 11 L5 11 L5 14 L2 14 Z M6.5 11 L9.5 11 L9.5 14 L6.5 14 Z M11 11 L14 11 L14 14 L11 14 Z", 0.85); }
    public static Node trash()     { return svg("M5.5 2 L10.5 2 L11.2 3.2 L14 3.2 L14 4.8 L2 4.8 L2 3.2 L4.8 3.2 Z M3.5 6 L12.5 6 L11.7 14 L4.3 14 Z", 0.9); }

    // --- Actions principales ---
    public static Node file()      { return svg("M3 2 L9.5 2 L13 5.5 L13 14 L3 14 Z M9 3.5 L9 6 L11.5 6 Z", 0.9); }
    public static Node sparkles()  { return svg("M8 1 L9.5 5.5 L14 7 L9.5 8.5 L8 13 L6.5 8.5 L2 7 L6.5 5.5 Z M13 11 L13.7 13 L15.5 13.7 L13.7 14.4 L13 16 L12.3 14.4 L10.5 13.7 L12.3 13 Z", 0.85); }
    public static Node textDoc()   { return svg("M3 2 L13 2 L13 14 L3 14 Z M5 5 L11 5 L11 6.4 L5 6.4 Z M5 8 L11 8 L11 9.4 L5 9.4 Z M5 11 L9 11 L9 12.4 L5 12.4 Z", 0.9); }
    public static Node check()     { return svg("M6.2 11.4 L2.8 8 L1.6 9.2 L6.2 13.8 L14.6 5.4 L13.4 4.2 Z", 0.95); }
    public static Node moon()      { return svg("M9.8 2.2 C6.4 2.2 3.6 5 3.6 8.4 C3.6 11.8 6.4 14.6 9.8 14.6 C11.4 14.6 12.9 14 14 12.9 C11.4 12.7 9.4 10.5 9.4 7.8 C9.4 5.5 10.8 3.5 12.8 2.7 C11.9 2.4 10.9 2.2 9.8 2.2 Z", 0.9); }
}
