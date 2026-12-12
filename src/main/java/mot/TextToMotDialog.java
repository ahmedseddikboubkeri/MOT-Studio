package mot;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;


public final class TextToMotDialog {



    private static final String SAMPLE_STRUCTURED =
            "== Niveau 1 : modèle principal ==\n"
            + "[P] Gestion des inscriptions | Processus global\n"
            + "[P] Accueil du candidat\n"
            + "[P] Vérification du dossier\n"
            + "[P] Validation de l'inscription\n"
            + "[C] Candidat\n"
            + "[C] Dossier d'inscription\n"
            + "[C] Attestation\n"
            + "[R] Dossier complet obligatoire\n"
            + "[FC] Candidat #2026-018 (S. Mansouri)\n\n"
            + "Gestion des inscriptions --C--> Accueil du candidat\n"
            + "Gestion des inscriptions --C--> Vérification du dossier\n"
            + "Gestion des inscriptions --C--> Validation de l'inscription\n"
            + "Accueil du candidat --P--> Vérification du dossier\n"
            + "Vérification du dossier --P--> Validation de l'inscription\n"
            + "Candidat --I/P--> Accueil du candidat\n"
            + "Dossier d'inscription --I/P--> Vérification du dossier\n"
            + "Dossier complet obligatoire --R--> Vérification du dossier\n"
            + "Validation de l'inscription --I/P--> Attestation\n"
            + "Candidat --I--> Candidat #2026-018 (S. Mansouri)\n\n"
            + "Sous-modèle : Vérification du dossier\n"
            + "[P] Vérification du dossier\n"
            + "[P] Contrôler les pièces\n"
            + "[P] Confirmer l'éligibilité\n"
            + "Vérification du dossier --C--> Contrôler les pièces\n"
            + "Vérification du dossier --C--> Confirmer l'éligibilité\n"
            + "Contrôler les pièces --P--> Confirmer l'éligibilité";



    private TextToMotDialog() {}

    public static void show(Stage owner, boolean darkTheme, String currentLevelTitle,
                            BiConsumer<MotTextParser.ParseResult, Boolean> onApply) {
        final Stage dialog = new Stage();
        dialog.initOwner(owner);
        dialog.initModality(Modality.WINDOW_MODAL);
        dialog.setTitle("Texte → Modèle MOT");

        BorderPane root = new BorderPane();
        root.setPadding(new Insets(16));
        if (darkTheme) root.getStyleClass().add("dark");

        // --- En-tête ---
        Label title = new Label("✦  Convertisseur Texte → Modèle MOT");
        title.getStyleClass().add("card-title");
        Label sub = new Label("Décrivez syntaxe structurée MOT. "
                + "La grammaire MOT (C, S, P, I/P, R, I) est vérifiée automatiquement.");
        sub.getStyleClass().add("muted");
        sub.setWrapText(true);

        ComboBox<MotTextParser.Mode> modeBox = new ComboBox<MotTextParser.Mode>(
                FXCollections.observableArrayList(MotTextParser.Mode.values()));
        modeBox.setValue(MotTextParser.Mode.AUTO);

        TextArea input = new TextArea();
        input.setWrapText(true);
        input.setPromptText("Collez ou rédigez ici votre description de processus ou votre syntaxe MOT...\n\n"
                + "Astuce : utilisez « Modèles d'exemple » pour découvrir les formats pris en charge.");
        input.setStyle("-fx-font-family: 'Segoe UI', 'Consolas', sans-serif; -fx-font-size: 13px;");







        ToggleButton helpBtn = new ToggleButton("Aide syntaxe");

        HBox headerControls = new HBox(8, new Label("Mode :"), modeBox, helpBtn);
        headerControls.setAlignment(Pos.CENTER_RIGHT);

        HBox headerBar = new HBox(12, new VBox(3, title, sub), spacer(), headerControls);
        headerBar.getStyleClass().add("pill");
        headerBar.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(headerBar.getChildren().get(0), Priority.ALWAYS);

        // --- Aide syntaxe (repliable) ---
        Label helpText = new Label(
                 "• Syntaxe structurée : [C] Concept  |  [P] Procédure  |  [R] Principe  |  [FC]/[FP]/[FR] Factuels\n"
                + "  Relations : Source --C--> Cible  (C, S, P, I/P, R, I)   •   Sous-modèle : « Sous-modèle : Nom »");
        helpText.setWrapText(true);
        helpText.getStyleClass().add("small");
        VBox helpCard = new VBox(helpText);
        helpCard.getStyleClass().add("card");
        helpCard.setPadding(new Insets(10, 14, 10, 14));
        setVisibleManaged(helpCard, false);
        helpBtn.selectedProperty().addListener((o, a, on) -> setVisibleManaged(helpCard, on));

        VBox topArea = new VBox(10, headerBar, helpCard);
        BorderPane.setMargin(topArea, new Insets(0, 0, 12, 0));
        root.setTop(topArea);

        // --- Zone centrale : Éditeur à gauche, Aperçu & Validation à droite ---
        Label inTitle = new Label("Texte source");
        inTitle.getStyleClass().add("small");
        Button analyzeBtn = new Button("Analyser le texte", Icons.check());
        analyzeBtn.getStyleClass().add("primary");
        HBox leftBottom = new HBox(8, spacer(), analyzeBtn);
        leftBottom.setAlignment(Pos.CENTER_RIGHT);
        VBox leftCard = new VBox(8, inTitle, input, leftBottom);
        leftCard.getStyleClass().add("card");
        VBox.setVgrow(input, Priority.ALWAYS);

        Label outTitle = new Label("Aperçu & Validation MOT");
        outTitle.getStyleClass().add("small");
        Label summaryBadge = new Label("En attente d'analyse");
        summaryBadge.getStyleClass().add("badge");
        Label statusLabel = new Label("");
        statusLabel.getStyleClass().add("muted");
        statusLabel.setWrapText(true);

        ListView<PreviewRow> previewList = new ListView<PreviewRow>();
        previewList.setCellFactory(lv -> new PreviewCell());
        previewList.setPlaceholder(new Label("Cliquez sur « Analyser le texte » pour prévisualiser le modèle MOT."));

        ListView<String> rulesList = new ListView<String>();
        rulesList.setPlaceholder(new Label("Aucun avertissement : la grammaire MOT est respectée."));

        TabPane previewTabs = new TabPane(
                new Tab("Éléments détectés", previewList),
                new Tab("Règles & Journal", rulesList)
        );
        previewTabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        VBox.setVgrow(previewTabs, Priority.ALWAYS);

        VBox rightCard = new VBox(8, new HBox(8, outTitle, spacer(), summaryBadge), statusLabel, previewTabs);
        rightCard.getStyleClass().add("card");

        SplitPane split = new SplitPane(leftCard, rightCard);
        split.setDividerPositions(0.5);
        split.setStyle("-fx-background-color: transparent; -fx-padding: 0;");
        root.setCenter(split);

        // --- Pied de page ---
        ToggleGroup targetGroup = new ToggleGroup();
        RadioButton replaceRadio = new RadioButton("Remplacer le modèle actuel");
        replaceRadio.setToggleGroup(targetGroup);
        replaceRadio.setSelected(true);
        RadioButton appendRadio = new RadioButton("Ajouter au niveau actuel (« " + currentLevelTitle + " »)");
        appendRadio.setToggleGroup(targetGroup);

        Button cancelBtn = new Button("Annuler");
        cancelBtn.setOnAction(e -> dialog.close());
        Button applyBtn = new Button("Générer le modèle MOT", Icons.sparkles());
        applyBtn.getStyleClass().add("primary");
        applyBtn.setDisable(true);

        HBox footer = new HBox(12, replaceRadio, appendRadio, spacer(), cancelBtn, applyBtn);
        footer.getStyleClass().add("pill");
        footer.setAlignment(Pos.CENTER_LEFT);
        BorderPane.setMargin(footer, new Insets(12, 0, 0, 0));
        root.setBottom(footer);

        // --- Logique d'analyse ---
        final MotTextParser.ParseResult[] currentResult = new MotTextParser.ParseResult[1];

        Runnable runAnalysis = () -> {
            MotTextParser.ParseResult res = MotTextParser.parse(input.getText(), modeBox.getValue());
            currentResult[0] = res;

            List<PreviewRow> rows = new ArrayList<PreviewRow>();
            for (MotTextParser.ParsedNode n : res.nodes) {
                String lvl = n.ownerId == null ? "Principal" : "Sous-modèle";
                rows.add(new PreviewRow(n.type.fill, n.type.stroke, n.name, n.type.label + "  •  " + lvl));
            }
            for (MotTextParser.ParsedRelation r : res.relations) {
                String sn = findName(res, r.sourceId);
                String tn = findName(res, r.targetId);
                String col = toHex(GraphView.edgeColor(r.type));
                rows.add(new PreviewRow(col, col, sn + "  —" + r.type.label + "→  " + tn, r.type.title));
            }
            previewList.setItems(FXCollections.observableArrayList(rows));

            List<String> msgs = new ArrayList<String>();
            for (String info : res.infos) msgs.add("ℹ  " + info);
            for (String w : res.warnings) msgs.add("⚠  " + w);
            rulesList.setItems(FXCollections.observableArrayList(msgs));

            summaryBadge.setText(res.nodes.size() + " connaissances  •  " + res.relations.size() + " relations");
            if (res.warnings.isEmpty() && !res.nodes.isEmpty()) {
                statusLabel.setText("✓ Conforme à la grammaire MOT (" + res.detectedMode.AUTO + ").");
            } else if (!res.warnings.isEmpty()) {
                statusLabel.setText("⚠ " + res.warnings.size() + " remarque(s) — consultez l'onglet « Règles & Journal ».");
            } else {
                statusLabel.setText("Aucun élément détecté.");
            }
            applyBtn.setDisable(res.nodes.isEmpty());
        };

        analyzeBtn.setOnAction(e -> runAnalysis.run());


        applyBtn.setOnAction(e -> {
            if (currentResult[0] == null || currentResult[0].nodes.isEmpty()) {
                runAnalysis.run();
            }
            if (currentResult[0] != null && !currentResult[0].nodes.isEmpty()) {
                onApply.accept(currentResult[0], replaceRadio.isSelected());
                dialog.close();
            }
        });

        // Pré-remplir avec un exemple clair pour guider l'utilisateur dès l'ouverture
        input.setText(SAMPLE_STRUCTURED);
        runAnalysis.run();

        Scene scene = new Scene(root, 1040, 680);
        scene.getStylesheets().add(TextToMotDialog.class.getResource("/mot/app.css").toExternalForm());
        dialog.setScene(scene);
        dialog.showAndWait();
    }

    private static String findName(MotTextParser.ParseResult res, String id) {
        for (MotTextParser.ParsedNode n : res.nodes) {
            if (n.id.equals(id)) return n.name;
        }
        return id;
    }

    private static String toHex(Color c) {
        return String.format("#%02X%02X%02X",
                Math.round(c.getRed() * 255),
                Math.round(c.getGreen() * 255),
                Math.round(c.getBlue() * 255));
    }

    private static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r, Priority.ALWAYS);
        return r;
    }

    private static void setVisibleManaged(Node n, boolean on) {
        n.setVisible(on);
        n.setManaged(on);
    }

    private static final class PreviewRow {
        final String fill, stroke, title, sub;
        PreviewRow(String fill, String stroke, String title, String sub) {
            this.fill = fill; this.stroke = stroke; this.title = title; this.sub = sub;
        }
    }

    private static final class PreviewCell extends ListCell<PreviewRow> {
        @Override
        protected void updateItem(PreviewRow item, boolean empty) {
            super.updateItem(item, empty);
            if (empty || item == null) {
                setGraphic(null);
                setText(null);
                return;
            }
            Circle dot = new Circle(6, Color.web(item.fill));
            dot.setStroke(Color.web(item.stroke));
            dot.setStrokeWidth(1.8);
            Label t = new Label(item.title);
            t.getStyleClass().add("cell-title");
            Label s = new Label(item.sub);
            s.getStyleClass().add("cell-sub");
            HBox row = new HBox(10, dot, new VBox(2, t, s));
            row.setAlignment(Pos.CENTER_LEFT);
            setGraphic(row);
            setText(null);
        }
    }
}
