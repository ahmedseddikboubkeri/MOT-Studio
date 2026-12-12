package mot;

import javafx.beans.InvalidationListener;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.ListChangeListener;
import javafx.geometry.Point2D;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Group;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.WritableImage;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.*;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Zone de dessin : nœuds déplaçables (connaissances) et flèches (relations). */
public class GraphView extends Pane {

    public enum Tool {
        SELECT, CONCEPT, PROCEDURE, PRINCIPLE,
        FACT_CONCEPT, FACT_PROCEDURE, FACT_PRINCIPLE,
        LINK
    }

    public static final double GRID_SIZE = 24.0;

    public final ObjectProperty<Tool> tool = new SimpleObjectProperty<>(Tool.SELECT);
    public final ObjectProperty<Knowledge> selected = new SimpleObjectProperty<>();
    public final ObjectProperty<Relation> selectedRelation = new SimpleObjectProperty<>();
    public final BooleanProperty snapToGrid = new SimpleBooleanProperty(true);
    public final BooleanProperty darkTheme = new SimpleBooleanProperty(false);
    public Consumer<String> status = s -> {};
    public Runnable onMutate = () -> {};

    private final MotModel model;
    private final Group factualLayer = new Group();
    private final Group edgeLayer = new Group();
    private final Group nodeLayer = new Group();
    private final Map<Knowledge, NodeView> nodes = new HashMap<>();
    private final Map<Relation, EdgeView> edges = new HashMap<>();
    private Knowledge linkSource;

    private final Line factualLine = new Line();
    private final Label factualTitle = new Label("NIVEAU FACTUEL");

    static double w(Knowledge.Type t) {
        Knowledge.Type b = t.baseType();
        if (b == Knowledge.Type.CONCEPT) return 148;
        if (b == Knowledge.Type.PROCEDURE) return 188;
        return 196;
    }

    static double h(Knowledge.Type t) {
        Knowledge.Type b = t.baseType();
        if (b == Knowledge.Type.CONCEPT) return 52;
        if (b == Knowledge.Type.PROCEDURE) return 72;
        return 68;
    }

    static Color edgeColor(Relation.Type t) {
        switch (t) {
            case C:  return Color.web("#8A93A6");
            case S:  return Color.web("#A64DD6");
            case P:  return Color.web("#3E7BFA");
            case IP: return Color.web("#E39B00");
            case I:  return Color.web("#5C667A");
            default: return Color.web("#E04848");
        }
    }

    static Knowledge.Type typeFor(Tool t) {
        switch (t) {
            case CONCEPT: return Knowledge.Type.CONCEPT;
            case PROCEDURE: return Knowledge.Type.PROCEDURE;
            case PRINCIPLE: return Knowledge.Type.PRINCIPLE;
            case FACT_CONCEPT: return Knowledge.Type.FACT_CONCEPT;
            case FACT_PROCEDURE: return Knowledge.Type.FACT_PROCEDURE;
            case FACT_PRINCIPLE: return Knowledge.Type.FACT_PRINCIPLE;
            default: return null;
        }
    }

    public static double snap(double val, boolean enabled) {
        if (!enabled) return Math.max(0, val);
        return Math.max(0, Math.round(val / GRID_SIZE) * GRID_SIZE);
    }

    public GraphView(MotModel model) {
        this.model = model;
        setPrefSize(3200, 2200);
        setMinSize(3200, 2200);

        factualLine.setStartX(20);
        factualLine.setEndX(3180);
        factualLine.setStrokeWidth(1.6);
        factualLine.getStrokeDashArray().setAll(8.0, 6.0);
        factualLine.setMouseTransparent(true);

        factualTitle.setMouseTransparent(true);
        factualTitle.setLayoutX(28);
        factualLayer.getChildren().addAll(factualLine, factualTitle);
        factualLayer.setVisible(false);
        applyFactualTheme();

        darkTheme.addListener((o, a, b) -> {
            applyFactualTheme();
            edges.values().forEach(EdgeView::applyTheme);
        });

        getChildren().addAll(factualLayer, edgeLayer, nodeLayer);
        setBackground(dotBackground());

        model.knowledges.addListener((ListChangeListener<Knowledge>) c -> {
            while (c.next()) {
                if (c.wasRemoved()) for (Knowledge k : c.getRemoved()) {
                    NodeView nv = nodes.remove(k);
                    if (nv != null) nodeLayer.getChildren().remove(nv);
                    if (selected.get() == k) selected.set(null);
                    k.y.removeListener(factualBandListener);
                }
                if (c.wasAdded()) for (Knowledge k : c.getAddedSubList()) {
                    NodeView nv = new NodeView(k);
                    nodes.put(k, nv);
                    nodeLayer.getChildren().add(nv);
                    k.y.addListener(factualBandListener);
                }
            }
            applyLevel();
        });
        model.relations.addListener((ListChangeListener<Relation>) c -> {
            while (c.next()) {
                if (c.wasRemoved()) for (Relation r : c.getRemoved()) {
                    EdgeView ev = edges.remove(r);
                    if (ev != null) { ev.dispose(); edgeLayer.getChildren().remove(ev); }
                    if (selectedRelation.get() == r) selectedRelation.set(null);
                }
                if (c.wasAdded()) for (Relation r : c.getAddedSubList()) {
                    EdgeView ev = new EdgeView(r);
                    edges.put(r, ev);
                    edgeLayer.getChildren().add(ev);
                }
            }
            applyLevel();
        });
        model.current.addListener((o, a, b) -> { clearSelection(); linkSource = null; applyLevel(); });
        selected.addListener((o, a, b) -> nodes.values().forEach(NodeView::refresh));
        selectedRelation.addListener((o, a, b) -> edges.values().forEach(EdgeView::refresh));
        tool.addListener((o, a, b) -> { linkSource = null; if (b == Tool.LINK) status.accept("Relation : cliquez sur la connaissance source."); });

        // Clic sur le fond
        setOnMouseClicked(e -> {
            if (e.getTarget() != this || e.getButton() != MouseButton.PRIMARY) return;
            final Knowledge.Type type = typeFor(tool.get());
            if (type == null) {
                clearSelection();
                linkSource = null;
                if (e.getClickCount() == 2) {
                    promptCreateNode(Knowledge.Type.CONCEPT, e.getX(), e.getY());
                }
                return;
            }
            promptCreateNode(type, e.getX(), e.getY());
        });

        setOnContextMenuRequested(e -> {
            if (e.getTarget() != this) return;
            ContextMenu cm = new ContextMenu();
            double gx = e.getX(), gy = e.getY();
            MenuItem addC = new MenuItem("Ajouter Concept");
            addC.setOnAction(ev -> promptCreateNode(Knowledge.Type.CONCEPT, gx, gy));
            MenuItem addP = new MenuItem("Ajouter Procédure");
            addP.setOnAction(ev -> promptCreateNode(Knowledge.Type.PROCEDURE, gx, gy));
            MenuItem addR = new MenuItem("Ajouter Principe");
            addR.setOnAction(ev -> promptCreateNode(Knowledge.Type.PRINCIPLE, gx, gy));
            MenuItem addFC = new MenuItem("Ajouter Fait (Concept factuel)");
            addFC.setOnAction(ev -> promptCreateNode(Knowledge.Type.FACT_CONCEPT, gx, gy));
            MenuItem addFP = new MenuItem("Ajouter Trace (Procédure factuelle)");
            addFP.setOnAction(ev -> promptCreateNode(Knowledge.Type.FACT_PROCEDURE, gx, gy));
            cm.getItems().addAll(addC, addP, addR, new SeparatorMenuItem(), addFC, addFP);
            cm.show(this, e.getScreenX(), e.getScreenY());
        });
    }

    private void applyFactualTheme() {
        boolean dark = darkTheme.get();
        factualLine.setStroke(Color.web(dark ? "#46506B" : "#B8C2D1"));
        factualTitle.setStyle(dark
                ? "-fx-text-fill: #9AA5C2; -fx-font-weight: bold; -fx-font-size: 12px; -fx-letter-spacing: 0.8px;"
                : "-fx-text-fill: #646E82; -fx-font-weight: bold; -fx-font-size: 12px; -fx-letter-spacing: 0.8px;");
    }

    public void promptCreateNode(Knowledge.Type type, double clickX, double clickY) {
        TextInputDialog d = new TextInputDialog(type.label);
        d.setTitle("Nouvelle connaissance");
        d.setHeaderText(null);
        d.setContentText("Nom :");
        d.showAndWait().filter(s -> !s.trim().isEmpty()).ifPresent(name -> {
            onMutate.run();
            double nx = snap(clickX - w(type) / 2, snapToGrid.get());
            double ny = snap(clickY - h(type) / 2, snapToGrid.get());
            Knowledge k = model.add(type, name.trim(), nx, ny);
            select(k);
            tool.set(Tool.SELECT);
            status.accept("✓ Ajouté : « " + k.name.get() + " »");
        });
    }

    public void startLinkFrom(Knowledge k) {
        tool.set(Tool.LINK);
        linkSource = k;
        select(k);
        status.accept("Source : « " + k.name.get() + " ». Cliquez maintenant sur la cible.");
    }

    private final InvalidationListener factualBandListener = o -> updateFactualSeparator();

    private void updateFactualSeparator() {
        Knowledge cur = model.current.get();
        double minFactY = Double.MAX_VALUE;
        double maxAbsY = 0;
        boolean hasFact = false;
        boolean hasAbs = false;
        for (Knowledge k : model.knowledges) {
            if (k.owner != cur) continue;
            if (k.type.factual) {
                hasFact = true;
                minFactY = Math.min(minFactY, k.y.get());
            } else {
                hasAbs = true;
                maxAbsY = Math.max(maxAbsY, k.y.get() + h(k.type));
            }
        }
        if (!hasFact) {
            factualLayer.setVisible(false);
            return;
        }
        double sepY = hasAbs ? (maxAbsY + minFactY) / 2.0 : Math.max(40, minFactY - 55);
        factualLine.setStartY(sepY);
        factualLine.setEndY(sepY);
        factualTitle.setLayoutY(sepY + 8);
        factualLayer.setVisible(true);
    }

    private static Background dotBackground() {
        Canvas cv = new Canvas(24, 24);
        GraphicsContext g = cv.getGraphicsContext2D();
        g.setFill(Color.rgb(120, 130, 160, 0.38));
        g.fillOval(11, 11, 2.6, 2.6);
        SnapshotParameters sp = new SnapshotParameters();
        sp.setFill(Color.TRANSPARENT);
        return new Background(new BackgroundImage(cv.snapshot(sp, null),
                BackgroundRepeat.REPEAT, BackgroundRepeat.REPEAT,
                BackgroundPosition.DEFAULT, BackgroundSize.DEFAULT));
    }

    private void applyLevel() {
        Knowledge cur = model.current.get();
        for (NodeView nv : nodes.values()) {
            boolean on = nv.k.owner == cur;
            nv.setVisible(on);
            nv.setManaged(on);
            nv.badge.setVisible(model.hasChildren(nv.k));
        }
        for (EdgeView ev : edges.values()) ev.setVisible(ev.r.source.owner == cur);
        updateFactualSeparator();
    }

    // ---------- Sélection ----------

    public void select(Knowledge k) { selectedRelation.set(null); selected.set(k); }
    public void selectRelation(Relation r) { selected.set(null); selectedRelation.set(r); }
    public void clearSelection() { selected.set(null); selectedRelation.set(null); }

    public void deleteSelection() {
        if (selectedRelation.get() != null) {
            onMutate.run();
            model.relations.remove(selectedRelation.get());
            status.accept("Relation supprimée.");
        } else if (selected.get() != null) {
            Knowledge k = selected.get();
            if (model.hasChildren(k)) {
                Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                        "Cette connaissance possède un sous-modèle. Le supprimer aussi ?", ButtonType.OK, ButtonType.CANCEL);
                a.setHeaderText("Supprimer « " + k.name.get() + " »");
                if (a.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
            }
            onMutate.run();
            model.remove(k);
            status.accept("Connaissance supprimée.");
        }
    }

    // ---------- Création de relations  ----------

    private void handleLinkClick(Knowledge k) {
        if (linkSource == null) {
            linkSource = k;
            select(k);
            status.accept("Source : « " + k.name.get() + " ». Cliquez maintenant sur la cible.");
            return;
        }
        Knowledge src = linkSource;
        linkSource = null;
        EnumSet<Relation.Type> ok = Rules.allowed(src.type, k.type);
        if (src == k) { status.accept("✗ Une relation doit relier deux connaissances différentes."); return; }
        if (ok.isEmpty()) {
            status.accept("✗ Relation interdite par la grammaire MOT : " + src.type.label + " → " + k.type.label + ".");
            return;
        }
        Relation.Type chosen = ok.iterator().next();
        if (ok.size() > 1) {
            ChoiceDialog<Relation.Type> d = new ChoiceDialog<>(chosen, ok);
            d.setTitle("Type de relation");
            d.setHeaderText(src.type.label + " → " + k.type.label);
            d.setContentText("Relation :");
            java.util.Optional<Relation.Type> res = d.showAndWait();
            if (!res.isPresent()) { status.accept("Relation annulée."); return; }
            chosen = res.get();
        }
        onMutate.run();
        String err = model.addRelation(src, k, chosen);
        if (err != null) { status.accept("✗ " + err); return; }
        selectRelation(model.relations.get(model.relations.size() - 1));
        status.accept("✓ Relation " + chosen.label + " créée : " + src.name.get() + " → " + k.name.get());
    }

    // ---------- Export & Cadrage ----------

    public Rectangle2D currentContentBounds() {
        double minX = Double.MAX_VALUE, minY = Double.MAX_VALUE, maxX = 0, maxY = 0;
        int count = 0;
        for (Knowledge k : model.knowledges) {
            if (k.owner != model.current.get()) continue;
            count++;
            minX = Math.min(minX, k.x.get());
            minY = Math.min(minY, k.y.get());
            maxX = Math.max(maxX, k.x.get() + w(k.type));
            maxY = Math.max(maxY, k.y.get() + h(k.type));
        }
        if (count == 0) return null;
        double x0 = Math.max(0, minX - 60);
        double y0 = Math.max(0, minY - 60);
        return new Rectangle2D(x0, y0, Math.max(200, maxX + 60 - x0), Math.max(200, maxY + 60 - y0));
    }

    /** Image du contenu (à appeler avec un zoom de 100 %). */
    public WritableImage snapshotContent() {
        Rectangle2D b = currentContentBounds();
        if (b == null) return null;
        SnapshotParameters sp = new SnapshotParameters();
        sp.setFill(Color.web(darkTheme.get() ? "#151822" : "#F9FAFD"));
        sp.setViewport(b);
        return snapshot(sp, null);
    }

    // ---------- Géométrie ----------

    private static Point2D center(Knowledge k) {
        return new Point2D(k.x.get() + w(k.type) / 2, k.y.get() + h(k.type) / 2);
    }

    private static Point2D border(Knowledge k, Point2D c, Point2D other) {
        double dx = other.getX() - c.getX(), dy = other.getY() - c.getY();
        if (dx == 0 && dy == 0) return c;
        double hw = w(k.type) / 2, hh = h(k.type) / 2;
        Knowledge.Type b = k.type.baseType();
        double t = b == Knowledge.Type.PROCEDURE
                ? 1 / Math.sqrt(dx * dx / (hw * hw) + dy * dy / (hh * hh))
                : 1 / Math.max(Math.abs(dx) / hw, Math.abs(dy) / hh);
        return new Point2D(c.getX() + dx * t, c.getY() + dy * t);
    }

    // ----------node ----------

    private class NodeView extends StackPane {
        final Knowledge k;
        final Shape shape;
        final Label badge;
        double dragDX, dragDY, startX, startY;
        boolean movedDuringDrag;

        NodeView(Knowledge k) {
            this.k = k;
            double w = w(k.type), h = h(k.type);
            Knowledge.Type base = k.type.baseType();
            Shape s;
            if (base == Knowledge.Type.CONCEPT) {
                Rectangle r = new Rectangle(w, h);
                if (!k.type.factual) { r.setArcWidth(12); r.setArcHeight(12); }
                s = r;
            } else if (base == Knowledge.Type.PROCEDURE) {
                s = new Ellipse(w / 2, h / 2, w / 2, h / 2);
            } else {
                s = new Polygon(18, 0, w - 18, 0, w, h / 2, w - 18, h, 18, h, 0, h / 2);
            }
            if (k.type.factual) {
                s.getStrokeDashArray().setAll(5.0, 4.0);
            }
            shape = s;
            setPrefSize(w, h); setMinSize(w, h); setMaxSize(w, h);

            Label lbl = new Label();
            lbl.textProperty().bind(k.name);
            lbl.setWrapText(true);
            lbl.setMaxWidth(w - 28);
            lbl.setTextAlignment(TextAlignment.CENTER);
            lbl.getStyleClass().add("node-label");
            badge = new Label("⊕");
            badge.getStyleClass().add("child-badge");
            badge.setMouseTransparent(true);
            badge.setVisible(false);
            StackPane.setAlignment(badge, Pos.TOP_RIGHT);
            StackPane.setMargin(badge, new javafx.geometry.Insets(1, 9, 0, 0));
            getChildren().addAll(shape, lbl, badge);
            setPickOnBounds(false);

            k.fill.addListener((o, a, b) -> refresh());
            k.stroke.addListener((o, a, b) -> refresh());
            layoutXProperty().bindBidirectional(k.x);
            layoutYProperty().bindBidirectional(k.y);
            refresh();

            setOnMousePressed(e -> {
                if (e.getButton() != MouseButton.PRIMARY) return;
                e.consume();
                if (tool.get() == Tool.LINK) { handleLinkClick(k); return; }
                if (e.getClickCount() == 2 && tool.get() == Tool.SELECT) { model.current.set(k); return; }
                select(k);
                Point2D p = nodeLayer.sceneToLocal(e.getSceneX(), e.getSceneY());
                dragDX = p.getX() - k.x.get();
                dragDY = p.getY() - k.y.get();
                startX = k.x.get();
                startY = k.y.get();
                movedDuringDrag = false;
            });
            setOnMouseDragged(e -> {
                if (tool.get() == Tool.LINK || e.getButton() != MouseButton.PRIMARY) return;
                e.consume();
                if (!movedDuringDrag) {
                    onMutate.run();
                    movedDuringDrag = true;
                }
                Point2D p = nodeLayer.sceneToLocal(e.getSceneX(), e.getSceneY());
                k.x.set(snap(p.getX() - dragDX, snapToGrid.get()));
                k.y.set(snap(p.getY() - dragDY, snapToGrid.get()));
            });
            setOnMouseReleased(e -> {
                if (movedDuringDrag && Math.abs(k.x.get() - startX) < 0.5 && Math.abs(k.y.get() - startY) < 0.5) {
                    movedDuringDrag = false;
                }
            });

            setOnContextMenuRequested(e -> {
                e.consume();
                select(k);
                ContextMenu cm = new ContextMenu();
                MenuItem openM = new MenuItem("Ouvrir / créer le sous-modèle");
                openM.setOnAction(ev -> model.current.set(k));
                MenuItem linkM = new MenuItem("Tracer une relation depuis ce nœud");
                linkM.setOnAction(ev -> startLinkFrom(k));
                MenuItem resetStyle = new MenuItem("Réinitialiser la couleur par défaut");
                resetStyle.setOnAction(ev -> {
                    onMutate.run();
                    k.fill.set(k.type.fill);
                    k.stroke.set(k.type.stroke);
                });
                MenuItem delM = new MenuItem("Supprimer");
                delM.setOnAction(ev -> deleteSelection());
                cm.getItems().addAll(openM, linkM, resetStyle, new SeparatorMenuItem(), delM);
                cm.show(this, e.getScreenX(), e.getScreenY());
            });
        }

        void refresh() {
            boolean sel = selected.get() == k;
            try {
                shape.setFill(Color.web(k.fill.get()));
                shape.setStroke(Color.web(k.stroke.get()));
            } catch (IllegalArgumentException ignored) { }
            shape.setStrokeWidth(sel ? 3 : 1.7);
            setEffect(sel ? new javafx.scene.effect.DropShadow(16, Color.web("#3E63DD", 0.45)) : null);
        }
    }

    // ---------- flèche ----------

    private class EdgeView extends Group {
        final Relation r;
        final Line line = new Line(), hit = new Line();
        final Polygon head = new Polygon();
        final StackPane pill = new StackPane();
        final Text label = new Text();
        final InvalidationListener follow = o -> update();

        EdgeView(Relation r) {
            this.r = r;
            Color c = edgeColor(r.type);
            hit.setStroke(Color.rgb(0, 0, 0, 0.001));
            hit.setStrokeWidth(16);
            line.setStroke(c);
            head.setFill(c);

            label.setText(r.type.label);
            label.setFill(r.type == Relation.Type.I ? Color.web("#D64545") : c);
            label.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11));

            pill.getChildren().add(label);
            applyTheme();

            getChildren().addAll(hit, line, head, pill);
            hit.setOnMousePressed(e -> { e.consume(); selectRelation(r); });
            head.setOnMousePressed(e -> { e.consume(); selectRelation(r); });
            pill.setOnMousePressed(e -> { e.consume(); selectRelation(r); });

            setOnContextMenuRequested(e -> {
                e.consume();
                selectRelation(r);
                ContextMenu cm = new ContextMenu();
                MenuItem delR = new MenuItem("Supprimer la relation");
                delR.setOnAction(ev -> deleteSelection());
                cm.getItems().add(delR);
                cm.show(this, e.getScreenX(), e.getScreenY());
            });

            for (Knowledge k : new Knowledge[]{r.source, r.target}) { k.x.addListener(follow); k.y.addListener(follow); }
            update();
            refresh();
        }

        void applyTheme() {
            if (darkTheme.get()) {
                pill.setStyle("-fx-background-color: #1A1E2A; -fx-background-radius: 6; -fx-border-color: #3A425B; -fx-border-radius: 6; -fx-padding: 1 5;");
            } else {
                pill.setStyle("-fx-background-color: white; -fx-background-radius: 6; -fx-border-color: #CBD3E1; -fx-border-radius: 6; -fx-padding: 1 5;");
            }
        }

        void dispose() {
            for (Knowledge k : new Knowledge[]{r.source, r.target}) { k.x.removeListener(follow); k.y.removeListener(follow); }
        }

        void refresh() { line.setStrokeWidth(selectedRelation.get() == r ? 3.6 : 1.8); }

        void update() {
            Point2D a = center(r.source), b = center(r.target);
            Point2D p1 = border(r.source, a, b), p2 = border(r.target, b, a);
            for (Line l : new Line[]{line, hit}) {
                l.setStartX(p1.getX()); l.setStartY(p1.getY());
                l.setEndX(p2.getX()); l.setEndY(p2.getY());
            }
            double ang = Math.atan2(p2.getY() - p1.getY(), p2.getX() - p1.getX());
            double len = 12, wid = 5.0, cs = Math.cos(ang), sn = Math.sin(ang);
            head.getPoints().setAll(
                    p2.getX(), p2.getY(),
                    p2.getX() - len * cs + wid * sn, p2.getY() - len * sn - wid * cs,
                    p2.getX() - len * cs - wid * sn, p2.getY() - len * sn + wid * cs);
            double mx = (p1.getX() + p2.getX()) / 2;
            double my = (p1.getY() + p2.getY()) / 2;
            pill.autosize();
            pill.setLayoutX(mx - pill.getWidth() / 2);
            pill.setLayoutY(my - pill.getHeight() / 2);
        }
    }
}
