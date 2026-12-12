package mot;

import javafx.application.Application;
import javafx.collections.transformation.FilteredList;
import javafx.embed.swing.SwingFXUtils;
import javafx.event.ActionEvent;
import javafx.event.EventHandler;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.WritableImage;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Rectangle;
import javafx.scene.transform.Scale;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import javax.imageio.ImageIO;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class App extends Application {

    private final MotModel model = new MotModel();
    private final GraphView graph = new GraphView(model);
    private final Scale scale = new Scale(1, 1, 0, 0);
    private final Label status = new Label("Prêt.");
    private final Label counts = new Label();
    private final Label zoomLabel = new Label("100%");
    private final BorderPane root = new BorderPane();
    private Stage stage;
    private ScrollPane scroll;
    private final HBox crumbs = new HBox(4);
    private FilteredList<Knowledge> levelList;
    private String query = "";
    private File currentFile;
    private double zoom = 1.0;

    // Historique Annuler / Rétablir
    private final Deque<Snapshot> undoStack = new ArrayDeque<>();
    private final Deque<Snapshot> redoStack = new ArrayDeque<>();
    private boolean restoringHistory = false;

    private static final class Snapshot {
        final String serialized;
        final int currentIndex;
        Snapshot(String serialized, int currentIndex) {
            this.serialized = serialized;
            this.currentIndex = currentIndex;
        }
    }

    // Carte « Personnalisation »
    private final Label badge = new Label();
    private final TextField nameField = new TextField();
    private final TextArea descArea = new TextArea();
    private final TextArea noteArea = new TextArea();
    private final ColorPicker fillPicker = new ColorPicker();
    private final ColorPicker strokePicker = new ColorPicker();
    private final Label relInfo = new Label();
    private Knowledge bound;

    public static void main(String[] args) { launch(args); }

    @Override
    public void start(Stage stage) {
        this.stage = stage;
        graph.status = status::setText;
        graph.onMutate = this::recordUndo;
        graph.getTransforms().add(scale);

        Node top = buildTopBar();
        Node left = buildLeftPanel();
        BorderPane.setMargin(top, new Insets(14, 16, 12, 16));
        BorderPane.setMargin(left, new Insets(0, 0, 0, 16));

        ScrollPane sp = new ScrollPane(new Group(graph));
        scroll = sp;
        sp.setPannable(true);
        sp.getStyleClass().add("canvas-scroll");
        sp.addEventFilter(ScrollEvent.SCROLL, e -> {
            if (e.isControlDown() || e.isMetaDown() || Math.abs(e.getDeltaY()) > 0 && e.isAltDown()) {
                double factor = e.getDeltaY() > 0 ? 0.1 : -0.1;
                setZoom(zoom + factor);
                e.consume();
            }
        });

        StackPane center = new StackPane(sp, buildRightCard(), buildCrumbs());
        Rectangle clip = new Rectangle();
        clip.setArcWidth(30); clip.setArcHeight(30);
        clip.widthProperty().bind(center.widthProperty());
        clip.heightProperty().bind(center.heightProperty());
        center.setClip(clip);
        BorderPane.setMargin(center, new Insets(0, 16, 0, 12));

        HBox bar = new HBox(status, spacer(), counts);
        bar.getStyleClass().add("statusbar");
        status.getStyleClass().add("muted");
        counts.getStyleClass().add("muted");
        model.knowledges.addListener((javafx.beans.Observable o) -> updateCounts());
        model.relations.addListener((javafx.beans.Observable o) -> updateCounts());
        model.current.addListener((o, a, b) -> {
            updateFilter(); updateCounts(); refreshCrumbs();
            scroll.setHvalue(0); scroll.setVvalue(0);
            status.setText(b == null ? "Modèle principal (niveau 1)."
                    : "Sous-modèle de « " + b.name.get() + " » (niveau " + (model.path(b).size() + 1)
                    + "). Double-clic sur un nœud ⊕ pour descendre d'un niveau.");
        });

        root.setTop(top);
        root.setLeft(left);
        root.setCenter(center);
        root.setBottom(bar);

        Scene scene = new Scene(root, 1440, 880);
        scene.getStylesheets().add(getClass().getResource("/mot/app.css").toExternalForm());

        KeyCombination undoCombo = new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN);
        KeyCombination redoCombo = new KeyCodeCombination(KeyCode.Y, KeyCombination.SHORTCUT_DOWN);
        KeyCombination redoShiftCombo = new KeyCodeCombination(KeyCode.Z, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);

        scene.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (undoCombo.match(e)) { undo(); e.consume(); return; }
            if (redoCombo.match(e) || redoShiftCombo.match(e)) { redo(); e.consume(); return; }
            if (scene.getFocusOwner() instanceof TextInputControl) return;
            if (e.getCode() == KeyCode.DELETE || e.getCode() == KeyCode.BACK_SPACE) {
                graph.deleteSelection(); e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                graph.tool.set(GraphView.Tool.SELECT); graph.clearSelection();
            } else if (e.getCode() == KeyCode.F) {
                fitToView(); e.consume();
            }
        });

        buildGarage();
        finishExample("Garage automobile");
        undoStack.clear();
        redoStack.clear();

        stage.setTitle("MOT Studio");
        stage.setScene(scene);
        stage.show();
    }

    // ================= Historique Annuler / Rétablir =================

    private void recordUndo() {
        if (restoringHistory) return;
        try {
            Path tmp = Files.createTempFile("mot_undo_", ".mot");
            model.save(tmp);
            String txt = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
            Files.deleteIfExists(tmp);
            int curIdx = model.current.get() == null ? -1 : model.knowledges.indexOf(model.current.get());
            undoStack.push(new Snapshot(txt, curIdx));
            if (undoStack.size() > 40) undoStack.removeLast();
            redoStack.clear();
        } catch (Exception ignored) { }
    }

    private void applySnapshot(Snapshot snap) {
        restoringHistory = true;
        try {
            Path tmp = Files.createTempFile("mot_snap_", ".mot");
            Files.write(tmp, snap.serialized.getBytes(StandardCharsets.UTF_8));
            model.load(tmp);
            Files.deleteIfExists(tmp);
            if (snap.currentIndex >= 0 && snap.currentIndex < model.knowledges.size()) {
                model.current.set(model.knowledges.get(snap.currentIndex));
            } else {
                model.current.set(null);
            }
            graph.clearSelection();
            updateFilter();
            updateCounts();
            refreshCrumbs();
        } catch (Exception ex) {
            error(ex);
        } finally {
            restoringHistory = false;
        }
    }

    private void undo() {
        if (undoStack.isEmpty()) { status.setText("Rien à annuler."); return; }
        try {
            Path tmp = Files.createTempFile("mot_redo_", ".mot");
            model.save(tmp);
            String txt = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
            Files.deleteIfExists(tmp);
            int curIdx = model.current.get() == null ? -1 : model.knowledges.indexOf(model.current.get());
            redoStack.push(new Snapshot(txt, curIdx));
            applySnapshot(undoStack.pop());
            status.setText("↶ Action annulée.");
        } catch (Exception ex) { error(ex); }
    }

    private void redo() {
        if (redoStack.isEmpty()) { status.setText("Rien à rétablir."); return; }
        try {
            Path tmp = Files.createTempFile("mot_undo2_", ".mot");
            model.save(tmp);
            String txt = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
            Files.deleteIfExists(tmp);
            int curIdx = model.current.get() == null ? -1 : model.knowledges.indexOf(model.current.get());
            undoStack.push(new Snapshot(txt, curIdx));
            applySnapshot(redoStack.pop());
            status.setText("↷ Action rétablie.");
        } catch (Exception ex) { error(ex); }
    }

    // ================= Barre supérieure =================

    private Node buildTopBar() {
        Label logo = new Label("◆  MOT Studio");
        logo.getStyleClass().add("logo");
        logo.setMinWidth(Region.USE_PREF_SIZE);

        MenuButton file = new MenuButton("Fichier", Icons.file());
        file.setMinWidth(Region.USE_PREF_SIZE);
        file.getItems().addAll(
                item("Nouveau modèle", e -> { recordUndo(); model.clear(); currentFile = null; }),
                item("Ouvrir un fichier…", e -> openFile()),
                item("Enregistrer", e -> save(false)),
                item("Enregistrer sous…", e -> save(true)),
                new SeparatorMenuItem(),
                item("Convertir un texte en MOT…", e -> showTextToMot()),
                item("Afficher la description textuelle…", e -> showText()),
                item("Exporter en image PNG…", e -> exportPng()),
                new SeparatorMenuItem(),
                examplesMenu());

        HBox headerLeft = new HBox(10, logo, new Separator(Orientation.VERTICAL), file);
        headerLeft.setAlignment(Pos.CENTER_LEFT);

        Button textToMot = iconButton("Texte → MOT", Icons.sparkles(), "Convertir un texte libre ou structuré en modèle MOT", e -> showTextToMot());
        textToMot.getStyleClass().add("accent-soft");
        Button textDesc = iconButton("Description", Icons.textDoc(), "Afficher ou copier la description textuelle du modèle", e -> showText());
        Button validate = iconButton("Valider le modèle", Icons.check(), "Vérifier la conformité avec la grammaire MOT", e -> validateModel());
        validate.getStyleClass().add("primary");

        ToggleButton theme = new ToggleButton("Mode sombre", Icons.moon());
        theme.setMinWidth(Region.USE_PREF_SIZE);
        theme.setTooltip(new Tooltip("Basculer entre le thème clair et le thème sombre"));
        theme.selectedProperty().bindBidirectional(graph.darkTheme);
        theme.selectedProperty().addListener((o, a, on) -> {
            root.getStyleClass().remove("dark");
            if (on) root.getStyleClass().add("dark");
            theme.setText(on ? "Mode clair" : "Mode sombre");
        });

        HBox headerRight = new HBox(8, textToMot, textDesc, validate, new Separator(Orientation.VERTICAL), theme);
        headerRight.setAlignment(Pos.CENTER_RIGHT);

        HBox row1 = new HBox(12, headerLeft, spacer(), headerRight);
        row1.getStyleClass().addAll("pill", "toolbar-row");
        row1.setAlignment(Pos.CENTER_LEFT);

        // --- Ligne 2 : Outils de modélisation + Édition & Vue ---
        ToggleGroup tg = new ToggleGroup();
        ToggleButton sel = toolButton(tg, "Sélection", Icons.select(), "Sélectionner et déplacer les nœuds (Échap)", GraphView.Tool.SELECT);
        ToggleButton con = toolButton(tg, "Concept", Icons.concept(), "Ajouter un Concept (objet, acteur, document)", GraphView.Tool.CONCEPT);
        ToggleButton pro = toolButton(tg, "Procédure", Icons.procedure(), "Ajouter une Procédure (action, étape, processus)", GraphView.Tool.PROCEDURE);
        ToggleButton pri = toolButton(tg, "Principe", Icons.principle(), "Ajouter un Principe (règle, contrainte, condition)", GraphView.Tool.PRINCIPLE);

        MenuButton factMenu = new MenuButton("Factuel", Icons.factual());
        factMenu.setMinWidth(Region.USE_PREF_SIZE);
        factMenu.setTooltip(new Tooltip("Ajouter un élément du niveau factuel (Fait, Trace, Règle appliquée)"));
        factMenu.getItems().addAll(
                item("Concept factuel (Fait)", e -> graph.tool.set(GraphView.Tool.FACT_CONCEPT)),
                item("Procédure factuelle (Trace)", e -> graph.tool.set(GraphView.Tool.FACT_PROCEDURE)),
                item("Principe factuel (Règle appliquée)", e -> graph.tool.set(GraphView.Tool.FACT_PRINCIPLE))
        );

        ToggleButton lnk = toolButton(tg, "Relation", Icons.link(), "Relier deux connaissances (C, S, P, I/P, R, I)", GraphView.Tool.LINK);
        sel.setSelected(true);
        tg.selectedToggleProperty().addListener((o, a, b) -> {
            if (b != null) graph.tool.set((GraphView.Tool) b.getUserData());
        });
        graph.tool.addListener((o, a, t) -> {
            boolean found = false;
            for (Toggle tt : tg.getToggles()) {
                if (tt.getUserData() == t) {
                    tg.selectToggle(tt);
                    found = true;
                }
            }
            if (!found) tg.selectToggle(null);
            factMenu.setStyle(t.name().startsWith("FACT_")
                    ? "-fx-background-color: #FFF5B8; -fx-text-fill: #5C5200; -fx-font-weight: bold;"
                    : "");
        });

        HBox toolsPill = new HBox(4, sel, con, pro, pri, factMenu, lnk);
        toolsPill.getStyleClass().addAll("pill", "toolbar-row");
        toolsPill.setAlignment(Pos.CENTER_LEFT);

        Button undoBtn = iconButton("Annuler", Icons.undo(), "Annuler la dernière action (Ctrl+Z)", e -> undo());
        Button redoBtn = iconButton("Rétablir", Icons.redo(), "Rétablir l'action annulée (Ctrl+Y)", e -> redo());
        Button zoomOutBtn = iconButton("", Icons.zoomOut(), "Zoom arrière", e -> setZoom(zoom - 0.1));
        Button zoomInBtn = iconButton("", Icons.zoomIn(), "Zoom avant", e -> setZoom(zoom + 0.1));
        zoomLabel.getStyleClass().add("muted");
        zoomLabel.setMinWidth(44);
        zoomLabel.setAlignment(Pos.CENTER);
        Button fitBtn = iconButton("Cadrer", Icons.fit(), "Ajuster le zoom au contenu (F)", e -> fitToView());

        ToggleButton gridBtn = new ToggleButton("Grille", Icons.grid());
        gridBtn.setMinWidth(Region.USE_PREF_SIZE);
        gridBtn.setTooltip(new Tooltip("Activer/désactiver l'alignement sur la grille"));
        gridBtn.setSelected(true);
        gridBtn.selectedProperty().bindBidirectional(graph.snapToGrid);

        Button delBtn = iconButton("Supprimer", Icons.trash(), "Supprimer l'élément sélectionné (Suppr)", e -> graph.deleteSelection());
        delBtn.getStyleClass().add("danger");

        HBox viewPill = new HBox(4, undoBtn, redoBtn,
                new Separator(Orientation.VERTICAL),
                zoomOutBtn, zoomLabel, zoomInBtn, fitBtn, gridBtn,
                new Separator(Orientation.VERTICAL),
                delBtn);
        viewPill.getStyleClass().addAll("pill", "toolbar-row");
        viewPill.setAlignment(Pos.CENTER_RIGHT);

        HBox row2 = new HBox(10, toolsPill, spacer(), viewPill);
        row2.setAlignment(Pos.CENTER_LEFT);

        return new VBox(8, row1, row2);
    }

    private Button iconButton(String text, Node icon, String tooltip, EventHandler<ActionEvent> h) {
        Button b = new Button(text, icon);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setContentDisplay(ContentDisplay.LEFT);
        b.setGraphicTextGap(6);
        if (tooltip != null) b.setTooltip(new Tooltip(tooltip));
        b.setOnAction(h);
        return b;
    }

    private ToggleButton toolButton(ToggleGroup g, String text, Node icon, String tooltip, GraphView.Tool t) {
        ToggleButton b = new ToggleButton(text, icon);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.setGraphicTextGap(6);
        if (tooltip != null) b.setTooltip(new Tooltip(tooltip));
        b.setToggleGroup(g);
        b.setUserData(t);
        return b;
    }

    private MenuItem item(String t, EventHandler<ActionEvent> h) {
        MenuItem m = new MenuItem(t); m.setOnAction(h); return m;
    }

    private Button button(String t, EventHandler<ActionEvent> h) {
        Button b = new Button(t); b.setMinWidth(Region.USE_PREF_SIZE); b.setOnAction(h); return b;
    }

    private Region spacer() {
        Region r = new Region(); HBox.setHgrow(r, Priority.ALWAYS); return r;
    }

    private void setZoom(double z) {
        zoom = Math.max(0.4, Math.min(2.0, z));
        scale.setX(zoom); scale.setY(zoom);
        zoomLabel.setText(Math.round(zoom * 100) + "%");
    }

    private void fitToView() {
        Rectangle2D b = graph.currentContentBounds();
        if (b == null || scroll == null) {
            setZoom(1.0);
            if (scroll != null) { scroll.setHvalue(0); scroll.setVvalue(0); }
            return;
        }
        double vw = Math.max(400, scroll.getViewportBounds().getWidth() - 320);
        double vh = Math.max(300, scroll.getViewportBounds().getHeight() - 80);
        double zx = vw / b.getWidth();
        double zy = vh / b.getHeight();
        double targetZoom = Math.max(0.5, Math.min(1.3, Math.min(zx, zy)));
        setZoom(targetZoom);

        double contentW = 3200 * zoom;
        double contentH = 2200 * zoom;
        double maxH = Math.max(1, contentW - scroll.getViewportBounds().getWidth());
        double maxV = Math.max(1, contentH - scroll.getViewportBounds().getHeight());
        scroll.setHvalue(Math.max(0, Math.min(1, (b.getMinX() * zoom) / maxH)));
        scroll.setVvalue(Math.max(0, Math.min(1, (b.getMinY() * zoom) / maxV)));
        status.setText("Vue ajustée au contenu (" + Math.round(zoom * 100) + "%).");
    }

    private void updateCounts() {
        Knowledge cur = model.current.get();
        int nk = 0, nr = 0;
        for (Knowledge k : model.knowledges) if (k.owner == cur) nk++;
        for (Relation r : model.relations) if (r.source.owner == cur) nr++;
        counts.setText("Niveau " + (model.path(cur).size() + 1) + "   " + nk + " connaissances   "
                + nr + " relations   (total : " + model.knowledges.size() + ")");
    }

    private void updateFilter() {
        final String q = query;
        final Knowledge cur = model.current.get();
        levelList.setPredicate(k -> k.owner == cur && (q.isEmpty() || k.name.get().toLowerCase().contains(q)));
    }

    // ================= Fil d'Ariane (niveaux) =================

    private Node buildCrumbs() {
        crumbs.getStyleClass().add("crumbs");
        crumbs.setAlignment(Pos.CENTER_LEFT);
        crumbs.setMaxWidth(Region.USE_PREF_SIZE);
        crumbs.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(crumbs, Pos.TOP_LEFT);
        StackPane.setMargin(crumbs, new Insets(14));
        refreshCrumbs();
        return crumbs;
    }

    private void refreshCrumbs() {
        crumbs.getChildren().clear();
        Knowledge cur = model.current.get();
        if (cur != null) {
            Button up = button("↑ Niveau supérieur", e -> {
                Knowledge c = model.current.get();
                if (c != null) model.current.set(c.owner);
            });
            crumbs.getChildren().addAll(up, new Separator(Orientation.VERTICAL));
        }
        crumbs.getChildren().add(crumb("Modèle principal", null));
        for (Knowledge k : model.path(cur)) {
            Label sep = new Label("›");
            sep.getStyleClass().add("muted");
            crumbs.getChildren().addAll(sep, crumb(k.name.get(), k));
        }
    }

    private Button crumb(String text, Knowledge target) {
        Button b = button(text, e -> model.current.set(target));
        b.getStyleClass().add("crumb");
        if (target == model.current.get()) b.getStyleClass().add("crumb-current");
        return b;
    }

    // ================= Panneau gauche : connaissances + notes =================

    private Node buildLeftPanel() {
        levelList = new FilteredList<>(model.knowledges, k -> k.owner == model.current.get());
        TextField search = new TextField();
        search.setPromptText("Rechercher dans ce niveau");
        search.textProperty().addListener((o, a, b) -> { query = b.toLowerCase().trim(); updateFilter(); });
        ListView<Knowledge> list = new ListView<>(levelList);
        list.setCellFactory(v -> new KCell(false));
        list.setPlaceholder(new Label("Aucune connaissance. Choisissez un outil et cliquez sur le canevas."));

        FilteredList<Knowledge> noted = new FilteredList<>(model.knowledges, k -> !MotModel.blank(k.note.get()));
        ListView<Knowledge> notes = new ListView<>(noted);
        notes.setCellFactory(v -> new KCell(true));
        notes.setPlaceholder(new Label("Aucune note. Ajoutez-en dans le panneau Personnalisation."));

        syncSelection(list);
        syncSelection(notes);

        VBox v1 = new VBox(8, search, list);
        v1.setPadding(new Insets(10, 0, 0, 0));
        VBox.setVgrow(list, Priority.ALWAYS);
        VBox v2 = new VBox(notes);
        v2.setPadding(new Insets(10, 0, 0, 0));
        VBox.setVgrow(notes, Priority.ALWAYS);

        TabPane tabs = new TabPane(new Tab("Connaissances", v1), new Tab("Notes", v2));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox panel = new VBox(tabs);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        panel.getStyleClass().add("card");
        panel.setPrefWidth(272);
        panel.setMinWidth(272);
        return panel;
    }

    private void syncSelection(ListView<Knowledge> lv) {
        lv.getSelectionModel().selectedItemProperty().addListener((o, a, k) -> {
            if (k != null && k != graph.selected.get()) {
                if (k.owner != model.current.get()) model.current.set(k.owner);
                graph.select(k);
            }
        });
        graph.selected.addListener((o, a, k) -> {
            if (k == null) lv.getSelectionModel().clearSelection();
            else if (lv.getSelectionModel().getSelectedItem() != k) lv.getSelectionModel().select(k);
        });
    }

    private class KCell extends ListCell<Knowledge> {
        private final boolean showNote;
        KCell(boolean showNote) { this.showNote = showNote; }

        @Override
        protected void updateItem(Knowledge k, boolean empty) {
            super.updateItem(k, empty);
            if (empty || k == null) { setGraphic(null); setText(null); return; }
            Circle dot = new Circle(6, Color.web(k.fill.get()));
            dot.setStroke(Color.web(k.stroke.get()));
            dot.setStrokeWidth(2);
            Label title = new Label(k.name.get());
            title.getStyleClass().add("cell-title");
            Label sub = new Label(showNote ? k.note.get() : k.type.label);
            sub.getStyleClass().add("cell-sub");
            if (showNote) { sub.setWrapText(true); sub.setMaxWidth(190); }
            VBox texts = new VBox(2, title, sub);
            if (showNote) {
                Label where = new Label("↳ " + model.levelTitle(k.owner));
                where.getStyleClass().add("cell-sub");
                texts.getChildren().add(where);
            }
            HBox row = new HBox(10, dot, texts);
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
            setText(null);
        }
    }

    // ================= Carte droite : personnalisation =================

    private Node buildRightCard() {
        Label title = new Label("Personnalisation");
        title.getStyleClass().add("card-title");
        Label empty = new Label("Sélectionnez une connaissance ou une relation pour la modifier.");
        empty.setWrapText(true);
        empty.getStyleClass().add("muted");

        badge.getStyleClass().add("badge");
        descArea.setPrefRowCount(3); descArea.setWrapText(true);
        descArea.setPromptText("Description de la connaissance");
        noteArea.setPrefRowCount(3); noteArea.setWrapText(true);
        noteArea.setPromptText("Ajouter une note");
        fillPicker.setMaxWidth(Double.MAX_VALUE);
        strokePicker.setMaxWidth(Double.MAX_VALUE);
        fillPicker.setOnAction(e -> {
            if (bound != null) {
                recordUndo();
                bound.fill.set(hex(fillPicker.getValue()));
            }
        });
        strokePicker.setOnAction(e -> {
            if (bound != null) {
                recordUndo();
                bound.stroke.set(hex(strokePicker.getValue()));
            }
        });

        HBox swatches = new HBox(6);
        swatches.setAlignment(Pos.CENTER_LEFT);
        String[][] presets = {
            {"#E4ECFF", "#3E63DD"},
            {"#D5F5E6", "#1A936F"},
            {"#FFE1E1", "#D64545"},
            {"#FFF5B8", "#8A7B00"},
            {"#F3E8FF", "#7E22CE"},
            {"#F4F4F5", "#18181B"}
        };
        for (String[] pr : presets) {
            Button sw = new Button();
            sw.getStyleClass().add("swatch-btn");
            sw.setStyle("-fx-background-color: " + pr[0] + "; -fx-border-color: " + pr[1] + ";");
            sw.setOnAction(e -> {
                if (bound != null) {
                    recordUndo();
                    bound.fill.set(pr[0]);
                    bound.stroke.set(pr[1]);
                    fillPicker.setValue(Color.web(pr[0]));
                    strokePicker.setValue(Color.web(pr[1]));
                }
            });
            swatches.getChildren().add(sw);
        }

        HBox colors = new HBox(10, labeled("Remplissage", fillPicker), labeled("Contour", strokePicker));
        HBox.setHgrow(colors.getChildren().get(0), Priority.ALWAYS);
        HBox.setHgrow(colors.getChildren().get(1), Priority.ALWAYS);
        Button delK = button("Supprimer la connaissance", e -> graph.deleteSelection());
        delK.getStyleClass().add("danger");
        delK.setMaxWidth(Double.MAX_VALUE);
        Button openSub = button("Ouvrir le sous-modèle  ▸", e -> { if (bound != null) model.current.set(bound); });
        openSub.getStyleClass().add("primary");
        openSub.setMaxWidth(Double.MAX_VALUE);
        Label hint = new Label("Double-clic sur un nœud : ouvrir (ou créer) son sous-modèle.");
        hint.setWrapText(true);
        hint.getStyleClass().add("small");
        VBox knowledgeBox = new VBox(8, badge, labeled("Nom", nameField), labeled("Description", descArea),
                labeled("Note", noteArea), labeled("Palettes rapides", swatches), colors, openSub, hint, delK);

        relInfo.setWrapText(true);
        Button delR = button("Supprimer la relation", e -> graph.deleteSelection());
        delR.getStyleClass().add("danger");
        delR.setMaxWidth(Double.MAX_VALUE);
        VBox relationBox = new VBox(10, relInfo, delR);

        VBox card = new VBox(12, title, empty, knowledgeBox, relationBox);
        card.getStyleClass().add("card");
        card.setPrefWidth(292);
        card.setMaxWidth(Region.USE_PREF_SIZE);
        card.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane.setAlignment(card, Pos.TOP_RIGHT);
        StackPane.setMargin(card, new Insets(14));

        Runnable refresh = () -> {
            Knowledge k = graph.selected.get();
            Relation r = graph.selectedRelation.get();
            bindCard(k);
            show(knowledgeBox, k != null);
            show(relationBox, r != null);
            show(empty, k == null && r == null);
            if (r != null) relInfo.setText(r.source.name.get() + "   —" + r.type.label + "→   " + r.target.name.get()
                    + "\n" + r.type.title);
        };
        graph.selected.addListener((o, a, b) -> refresh.run());
        graph.selectedRelation.addListener((o, a, b) -> refresh.run());
        refresh.run();
        return card;
    }

    private void bindCard(Knowledge k) {
        if (bound != null) {
            nameField.textProperty().unbindBidirectional(bound.name);
            descArea.textProperty().unbindBidirectional(bound.description);
            noteArea.textProperty().unbindBidirectional(bound.note);
        }
        bound = null;
        if (k != null) {
            nameField.textProperty().bindBidirectional(k.name);
            descArea.textProperty().bindBidirectional(k.description);
            noteArea.textProperty().bindBidirectional(k.note);
            badge.setText(k.type.label);
            fillPicker.setValue(Color.web(k.fill.get()));
            strokePicker.setValue(Color.web(k.stroke.get()));
            bound = k;
        }
    }

    private static VBox labeled(String text, Node field) {
        Label l = new Label(text);
        l.getStyleClass().add("small");
        return new VBox(4, l, field);
    }

    private static void show(Node n, boolean on) { n.setVisible(on); n.setManaged(on); }

    private static String hex(Color c) {
        return String.format("#%02X%02X%02X", Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255), Math.round(c.getBlue() * 255));
    }

    // ================= Actions =================

    private FileChooser chooser() {
        FileChooser fc = new FileChooser();
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Modèle MOT (*.mot)", "*.mot"));
        return fc;
    }

    private void openFile() {
        File f = chooser().showOpenDialog(stage);
        if (f == null) return;
        try {
            recordUndo();
            model.load(f.toPath());
            currentFile = f;
            status.setText("Ouvert : " + f.getName());
        } catch (Exception ex) { error(ex); }
    }

    private void save(boolean saveAs) {
        if (saveAs || currentFile == null) {
            File f = chooser().showSaveDialog(stage);
            if (f == null) return;
            if (!f.getName().endsWith(".mot")) f = new File(f.getPath() + ".mot");
            currentFile = f;
        }
        try {
            model.save(currentFile.toPath());
            status.setText("Enregistré : " + currentFile.getName());
        } catch (Exception ex) { error(ex); }
    }

    private void exportPng() {
        FileChooser fc = new FileChooser();
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Image PNG", "*.png"));
        File f = fc.showSaveDialog(stage);
        if (f == null) return;
        double z = zoom;
        setZoom(1);
        WritableImage img = graph.snapshotContent();
        setZoom(z);
        if (img == null) { status.setText("Le modèle est vide : rien à exporter."); return; }
        try {
            ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", f);
            status.setText("Image exportée : " + f.getName());
        } catch (Exception ex) { error(ex); }
    }

    private void showTextToMot() {
        TextToMotDialog.show(stage, graph.darkTheme.get(), model.levelTitle(model.current.get()), (res, replace) -> {
            recordUndo();
            Knowledge targetOwner = replace ? null : model.current.get();
            if (replace) {
                model.clear();
                currentFile = null;
            }
            MotTextParser.applyToModel(res, model, targetOwner);
            if (replace) {
                model.current.set(null);
            }
            updateFilter();
            updateCounts();
            refreshCrumbs();
            fitToView();
            status.setText("✓ Modèle généré depuis le texte (" + res.nodes.size()
                    + " connaissances, " + res.relations.size() + " relations).");
        });
    }

    private void showText() {
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle("Description textuelle");
        TextArea ta = new TextArea(model.describe());
        ta.setEditable(false);
        ta.setPrefSize(580, 400);
        ta.setStyle("-fx-font-family: 'Consolas', 'Monospaced';");
        ButtonType copy = new ButtonType("Copier", ButtonBar.ButtonData.LEFT);
        d.getDialogPane().getButtonTypes().addAll(copy, ButtonType.CLOSE);
        d.getDialogPane().setContent(ta);
        d.showAndWait().ifPresent(bt -> {
            if (bt == copy) {
                ClipboardContent cc = new ClipboardContent();
                cc.putString(ta.getText());
                Clipboard.getSystemClipboard().setContent(cc);
            }
        });
    }

    private void validateModel() {
        List<String> issues = new ArrayList<>();
        Set<Knowledge> linked = new HashSet<>();
        for (Relation r : model.relations) {
            linked.add(r.source); linked.add(r.target);
            if (!Rules.allowed(r.source.type, r.target.type).contains(r.type))
                issues.add("Relation interdite : " + r.source.name.get() + " " + r.type.label + " " + r.target.name.get());
        }
        for (Knowledge k : model.knowledges)
            if (!linked.contains(k)) issues.add("Connaissance isolée : " + k.name.get() + "  [" + model.levelTitle(k.owner) + "]");
        Alert a = new Alert(issues.isEmpty() ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING);
        a.setTitle("Validation");
        a.setHeaderText(issues.isEmpty() ? "Le modèle respecte la grammaire MOT." : issues.size() + " point(s) à corriger");
        a.setContentText(issues.isEmpty()
                ? model.knowledges.size() + " connaissances, " + model.relations.size() + " relations."
                : String.join("\n", issues));
        a.showAndWait();
    }

    private void error(Exception ex) {
        Alert a = new Alert(Alert.AlertType.ERROR, ex.getMessage());
        a.setHeaderText("Opération impossible");
        a.showAndWait();
    }

    // ================= Exemples (multi-niveaux) =================

    private static final Relation.Type T_C = Relation.Type.C, T_S = Relation.Type.S, T_P = Relation.Type.P,
            T_IP = Relation.Type.IP, T_R = Relation.Type.R, T_I = Relation.Type.I;
    private static final Knowledge.Type K_C = Knowledge.Type.CONCEPT, K_P = Knowledge.Type.PROCEDURE,
            K_R = Knowledge.Type.PRINCIPLE, FC_C = Knowledge.Type.FACT_CONCEPT,
            FC_P = Knowledge.Type.FACT_PROCEDURE, FC_R = Knowledge.Type.FACT_PRINCIPLE;

    private Knowledge at;   // niveau en cours de construction (null = modele principal)

    private Menu examplesMenu() {
        Menu m = new Menu("Exemples");
        m.getItems().addAll(
                item("Garage automobile (TP 01, 4 niveaux + niveau factuel)", e -> { recordUndo(); model.clear(); buildGarage(); finishExample("Garage automobile"); }),
                item("Bibliothèque universitaire (3 niveaux + niveau factuel)", e -> { recordUndo(); model.clear(); buildLibrary(); finishExample("Bibliothèque universitaire"); }),
                item("Urgences hospitalières (3 niveaux + niveau factuel)", e -> { recordUndo(); model.clear(); buildEmergency(); finishExample("Urgences hospitalières"); }));
        return m;
    }

    private void finishExample(String name) {
        at = null;
        currentFile = null;
        model.current.set(null);
        updateFilter(); updateCounts(); refreshCrumbs();
        status.setText("Exemple « " + name + " » chargé. Double-clic sur un nœud ⊕ pour ouvrir son sous-modèle.");
    }

    private Knowledge n(Knowledge.Type t, String name, double x, double y) { return model.add(at, t, name, x, y); }
    private void rel(Knowledge a, Knowledge b, Relation.Type t) { model.addRelation(a, b, t); }
    private void level(Knowledge owner, Runnable r) { Knowledge prev = at; at = owner; r.run(); at = prev; }
    private Knowledge head(Knowledge owner) { return n(owner.type, owner.name.get(), 0, 0); }

    /** Cree une chaine de procedures reliees par C (depuis la tete) et P (entre elles). */
    private Knowledge[] steps(Knowledge head, String... names) {
        Knowledge[] s = new Knowledge[names.length];
        head.x.set(60 + (names.length - 1) * 120);
        head.y.set(40);
        for (int i = 0; i < names.length; i++) {
            s[i] = n(K_P, names[i], 60 + i * 240, 270);
            rel(head, s[i], T_C);
            if (i > 0) rel(s[i - 1], s[i], T_P);
        }
        return s;
    }

    private Knowledge input(Knowledge step, String name, double dx) {
        Knowledge c = n(K_C, name, step.x.get() + 21 + dx, 480);
        rel(c, step, T_IP);
        return c;
    }

    private Knowledge output(Knowledge step, String name, double dx) {
        Knowledge c = n(K_C, name, step.x.get() + 21 + dx, 480);
        rel(step, c, T_IP);
        return c;
    }

    private Knowledge rule(Knowledge step, String name, double dx) {
        Knowledge r = n(K_R, name, step.x.get() + 4 + dx, 140);
        rel(r, step, T_R);
        return r;
    }

    /** Sous-modele d'un concept : attributs (C) et specialisations (S, du particulier vers le general). */
    private void attrs(Knowledge owner, final String[] props, final String[] specs) {
        level(owner, () -> {
            int m = Math.max(props.length, specs.length);
            Knowledge h = n(K_C, owner.name.get(), 60 + (m - 1) * 95, 50);
            for (int i = 0; i < props.length; i++) rel(h, n(K_C, props[i], 60 + i * 190, 260), T_C);
            for (int i = 0; i < specs.length; i++) rel(n(K_C, specs[i], 60 + i * 190, 480), h, T_S);
        });
    }

    private static String[] list(String... s) { return s; }

    // ---------- Exemple 1 : garage (TP 01) ----------

    private void buildGarage() {
        at = null;
        Knowledge client1 = n(K_C, "Client", 130, 130);
        Knowledge globale = n(K_P, "Gestion globale du garage automobile", 380, 116);
        Knowledge facture1 = n(K_C, "Facture", 700, 130);
        final Knowledge gg = n(K_P, "Gestion d'un garage automobile", 380, 340);
        rel(client1, globale, T_IP); rel(globale, facture1, T_IP); rel(globale, gg, T_C);

        level(gg, () -> {
            Knowledge root = head(gg);
            root.x.set(520); root.y.set(140);
            Knowledge p1 = n(K_P, "Enregistrement d'un client", 80, 350);
            Knowledge p2 = n(K_P, "Prise en charge d'un véhicule", 330, 350);
            Knowledge p3 = n(K_P, "Diagnostic d'une panne", 580, 350);
            Knowledge p4 = n(K_P, "Réalisation d'une réparation", 830, 350);
            Knowledge p5 = n(K_P, "Établissement d'une facture", 1080, 350);
            for (Knowledge p : Arrays.asList(p1, p2, p3, p4, p5)) rel(root, p, T_C);
            rel(p1, p2, T_P); rel(p2, p3, T_P); rel(p3, p4, T_P); rel(p4, p5, T_P);

            Knowledge client = n(K_C, "Client", 90, 580);
            Knowledge vehicule = n(K_C, "Véhicule", 350, 580);
            Knowledge panne = n(K_C, "Panne", 580, 580);
            Knowledge diag = n(K_C, "Diagnostic", 700, 480);
            Knowledge piece = n(K_C, "Pièce de rechange", 750, 580);
            Knowledge meca = n(K_C, "Mécanicien", 920, 580);
            Knowledge rep = n(K_C, "Réparation", 1000, 480);
            Knowledge facture = n(K_C, "Facture", 1180, 580);
            rel(client, p1, T_IP); rel(vehicule, p2, T_IP); rel(panne, p3, T_IP);
            rel(p3, diag, T_IP); rel(diag, p4, T_IP); rel(piece, p4, T_IP); rel(meca, p4, T_IP);
            rel(p4, rep, T_IP); rel(rep, p5, T_IP); rel(p5, facture, T_IP);

            rel(n(K_R, "Un client existant n'est pas enregistré deux fois", 40, 140), p1, T_R);
            rel(n(K_R, "Vérification des informations du véhicule", 300, 140), p2, T_R);
            Knowledge rVal = n(K_R, "Validation des réparations avant facturation", 1070, 140);
            rel(rVal, p5, T_R);
            client.note.set("Vérifier l'absence dans le registre avant création de la fiche.");

            Knowledge fVehicule = n(FC_C, "Renault Clio 2018", 350, 740);
            Knowledge fPanne = n(FC_C, "Panne de freins", 580, 740);
            Knowledge fRep = n(FC_P, "Remplacement des plaquettes le 07/11/2026", 830, 730);
            Knowledge fRegle = n(FC_R, "Réparation de la Clio validée avant facturation", 1070, 732);

            rel(vehicule, fVehicule, T_I);
            rel(panne, fPanne, T_I);
            rel(p4, fRep, T_I);
            rel(rVal, fRegle, T_I);
            rel(fRegle, fRep, T_R);

            level(p1, () -> {
                Knowledge[] s = steps(head(p1), "Recueillir les coordonnées", "Vérifier si le client existe", "Créer la fiche client");
                input(s[0], "Client", 0); output(s[2], "Fiche client", 0);
                rule(s[2], "Un client existant n'est pas enregistré deux fois", 0);
            });
            level(p2, () -> {
                Knowledge[] s = steps(head(p2), "Relever les informations du véhicule", "Constater l'état à l'arrivée", "Ouvrir un dossier de réparation");
                Knowledge v = input(s[0], "Véhicule", 0);
                output(s[2], "Dossier de réparation", 0);
                rule(s[0], "Vérification des informations du véhicule", 0);
                Knowledge fv = n(FC_C, "Renault Clio 2018", v.x.get(), 640);
                rel(v, fv, T_I);
            });
            level(p3, () -> {
                Knowledge[] s = steps(head(p3), "Recueillir la description de la panne", "Contrôler le véhicule", "Identifier la cause", "Établir le diagnostic");
                Knowledge pa = input(s[0], "Panne", 0);
                input(s[1], "Mécanicien", 0);
                output(s[3], "Diagnostic", 0);
                Knowledge fp = n(FC_C, "Panne de freins", pa.x.get(), 640);
                rel(pa, fp, T_I);
            });
            level(p4, () -> {
                Knowledge[] s = steps(head(p4), "Préparer l'intervention", "Remplacer ou réparer les pièces", "Contrôler le résultat");
                input(s[0], "Diagnostic", 0);
                input(s[1], "Pièce de rechange", -70); input(s[1], "Mécanicien", 70);
                output(s[2], "Réparation", 0);
                Knowledge fp = n(FC_P, "Remplacement des plaquettes le 07/11/2026", s[1].x.get(), 640);
                rel(s[1], fp, T_I);
            });
            level(p5, () -> {
                Knowledge[] s = steps(head(p5), "Valider les réparations", "Calculer le coût des services", "Calculer le coût des pièces", "Émettre la facture");
                input(s[0], "Réparation", 0); input(s[2], "Pièce de rechange", 0); output(s[3], "Facture", 0);
                Knowledge rv = rule(s[0], "Validation des réparations avant facturation", 0);
                Knowledge fr = n(FC_R, "Réparation de la Clio validée avant facturation", s[0].x.get(), 640);
                rel(rv, fr, T_I);
            });

            attrs(client, list("Nom", "Prénom", "Téléphone", "Adresse"), list());
            attrs(vehicule, list("Immatriculation", "Marque", "Modèle", "Année de fabrication", "Kilométrage"), list());
            attrs(panne, list("Description de la panne", "Date de constatation"),
                    list("Panne de moteur", "Panne de freinage", "Panne de transmission"));
            attrs(meca, list("Nom", "Matricule", "Spécialité"), list());
            attrs(piece, list("Référence", "Désignation", "Prix unitaire"), list());
            attrs(rep, list("Date de début", "Date de fin", "Coût de la main-d'œuvre"), list());
            attrs(facture, list("Numéro de facture", "Date d'émission", "Montant total", "Ligne de facture"), list());
        });
    }

    // ---------- Exemple 2 : bibliotheque ----------

    private void buildLibrary() {
        at = null;
        Knowledge head = n(K_P, "Gestion d'une bibliothèque universitaire", 0, 0);
        Knowledge[] s = steps(head, "Inscription d'un lecteur", "Recherche d'un livre", "Emprunt d'un livre", "Retour d'un livre");
        Knowledge lecteur = input(s[0], "Lecteur", 0);
        input(s[1], "Catalogue", 0);
        Knowledge livre = input(s[2], "Livre", -70);
        Knowledge pret = output(s[2], "Prêt", 70);
        rel(pret, s[3], T_IP);
        Knowledge rMax = rule(s[2], "Maximum 3 livres par lecteur", 0);
        rule(s[3], "Pénalité en cas de retard", 0);

        Knowledge fLecteur = n(FC_C, "Lecteur #2026-0412 (A. Benali)", lecteur.x.get(), 640);
        Knowledge fLivre = n(FC_C, "Clean Code (ISBN 978-0132350884)", livre.x.get(), 640);
        Knowledge fEmprunt = n(FC_P, "Emprunt enregistré le 04/12/2026", s[2].x.get() + 40, 630);
        Knowledge fRegle = n(FC_R, "Quota vérifié : 1/3 livres empruntés", s[3].x.get(), 632);

        rel(lecteur, fLecteur, T_I);
        rel(livre, fLivre, T_I);
        rel(s[2], fEmprunt, T_I);
        rel(rMax, fRegle, T_I);
        rel(fRegle, fEmprunt, T_R);

        level(s[2], () -> {
            Knowledge[] t = steps(head(s[2]), "Vérifier l'inscription du lecteur", "Vérifier la disponibilité du livre",
                    "Enregistrer le prêt", "Fixer la date de retour");
            input(t[0], "Lecteur", 0); input(t[1], "Livre", 0); output(t[2], "Prêt", 0);
            rule(t[1], "Un livre déjà emprunté n'est pas disponible", 0);
        });
        attrs(livre, list("Titre", "Auteur", "ISBN", "Nombre d'exemplaires"), list("Roman", "Manuel", "Revue"));
        attrs(lecteur, list("Nom", "Numéro de carte", "Adresse e-mail"), list("Étudiant", "Enseignant"));
        attrs(pret, list("Date de prêt", "Date de retour prévue"), list());
    }

    // ---------- Exemple 3 : urgences hospitalieres ----------

    private void buildEmergency() {
        at = null;
        Knowledge head = n(K_P, "Prise en charge d'un patient aux urgences", 0, 0);
        Knowledge[] s = steps(head, "Accueil et enregistrement", "Triage", "Examen clinique", "Traitement", "Sortie ou hospitalisation");
        Knowledge patient = input(s[0], "Patient", -70);
        output(s[0], "Dossier médical", 70);
        input(s[1], "Infirmier", 0);
        input(s[2], "Médecin", -70);
        Knowledge diag = output(s[2], "Diagnostic", 70);
        rel(diag, s[3], T_IP);
        output(s[3], "Ordonnance", 0);
        Knowledge rPrio = rule(s[1], "Priorité selon la gravité", 0);
        rule(s[3], "Consentement du patient avant tout soin", 0);

        Knowledge fPatient = n(FC_C, "Patient #URG-884 (42 ans)", patient.x.get(), 640);
        Knowledge fDiag = n(FC_C, "Entorse cheville droite", diag.x.get(), 640);
        Knowledge fTriage = n(FC_P, "Triage effectué à 14h20 (Niveau 3)", s[1].x.get(), 630);
        Knowledge fRegle = n(FC_R, "Priorité 3 attribuée selon constantes", s[3].x.get(), 632);

        rel(patient, fPatient, T_I);
        rel(diag, fDiag, T_I);
        rel(s[1], fTriage, T_I);
        rel(rPrio, fRegle, T_I);
        rel(fRegle, fTriage, T_R);

        level(s[1], () -> {
            Knowledge[] t = steps(head(s[1]), "Mesurer les signes vitaux", "Évaluer la gravité", "Attribuer un niveau de priorité");
            input(t[0], "Patient", -70); input(t[0], "Infirmier", 70);
            output(t[2], "Niveau de priorité", 0);
            rule(t[1], "Priorité selon la gravité", 0);
        });
        attrs(patient, list("Nom", "Âge", "Motif d'admission", "Antécédents"), list());
    }
}
