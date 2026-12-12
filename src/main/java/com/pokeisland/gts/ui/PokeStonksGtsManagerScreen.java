package com.pokeisland.gts.ui;

import com.pokeisland.gts.hud.PokeStonksGtsAlertManager;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsDealHit;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsFlipOpportunity;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsPriceAlert;
import com.pokeisland.gts.hud.PokeStonksGtsAlertManager.GtsTransaction;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.List;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Écran de gestion des Alertes de Prix GTS (Sniper) et du Bilan / Historique Achats & Ventes GTS.
 */
public class PokeStonksGtsManagerScreen extends Screen {

    private final Screen parent;
    private String queryDraft = "";
    private String priceDraft = "";
    private boolean unitPriceMode = true;
    private int activeField = 0; // 0 = query, 1 = price
    private int rightTab = 0; // 0 = Achat-Revente (Flips 30j), 1 = Bilan & Historique
    private int alertScroll = 0;
    private int txScroll = 0;
    private int flipScroll = 0;

    public PokeStonksGtsManagerScreen(Screen parent) {
        super(Text.literal("PokéStonks - GTS Tracker"));
        this.parent = parent;
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x77041022);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        int winW = Math.min(this.width - 16, 436);
        int winH = Math.min(this.height - 16, 272);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        HudCanvasBridge bridge = PokeStonksInGameHud.getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, wx, wy, winW, winH, 9.0f);

        // Barre de titre
        drawGtsPill(context, bridge, uiCanvas, wx + 6, wy + 6, winW - 12, 18, 5.0f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, this.textRenderer, "★ GTS TRACKER & ALERTES PRIX", wx + 12, wy + 11, 0.80f, theme.accent, true);

        int closeX = wx + winW - 24;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14;
        context.fill(closeX, closeY, closeX + 14, closeY + 14, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 14, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", closeX + 4, closeY + 4, 0.75f, COLOR_WHITE, true);

        int colY = wy + 28;
        int colH = winH - 34;
        int leftW = 166;
        int rightX = wx + 6 + leftW + 6;
        int rightW = winW - 18 - leftW;

        // =====================================================================
        // Colonne Gauche : Alertes de Prix GTS
        // =====================================================================
        drawGtsPill(context, bridge, uiCanvas, wx + 6, colY, leftW, colH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "Alertes Prix (Sniper)", wx + 12, colY + 6, 0.74f, COLOR_GOLD, true);

        // Champ Mot-clé
        int qx = wx + 12;
        int qy = colY + 18;
        int qw = leftW - 12;
        drawGtsPill(context, bridge, uiCanvas, qx, qy, qw, 16, 4.0f, COLOR_PILL_DARK,
                activeField == 0 ? theme.accent : COLOR_PILL_BORDER);
        String qDisplay = queryDraft.isEmpty() ? "Mot-clé (ex: Master Ball)" : queryDraft;
        if (activeField == 0 && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            qDisplay = queryDraft + "_";
        }
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, qDisplay, qw - 8),
                qx + 5, qy + 5, 0.68f, queryDraft.isEmpty() ? COLOR_MUTED : COLOR_WHITE, true);

        // Champ Prix Max + Mode Unité/Lot
        int py = qy + 20;
        int pw = qw - 48;
        drawGtsPill(context, bridge, uiCanvas, qx, py, pw, 16, 4.0f, COLOR_PILL_DARK,
                activeField == 1 ? theme.accent : COLOR_PILL_BORDER);
        String pDisplay = priceDraft.isEmpty() ? "Prix max ($)" : priceDraft + " $";
        if (activeField == 1 && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            pDisplay = priceDraft + "_";
        }
        drawScaledText(context, this.textRenderer, truncate(this.textRenderer, pDisplay, pw - 8),
                qx + 5, py + 5, 0.68f, priceDraft.isEmpty() ? COLOR_MUTED : COLOR_WHITE, true);

        int modeX = qx + pw + 4;
        int modeW = 44;
        drawGtsPill(context, bridge, uiCanvas, modeX, py, modeW, 16, 4.0f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, unitPriceMode ? "Unité" : "Lot",
                modeX + 10, py + 5, 0.66f, COLOR_GOLD, true);

        // Bouton Ajouter
        int addY = py + 20;
        boolean canAdd = !queryDraft.isBlank() && parsePositivePrice(priceDraft) > 0.0;
        boolean hovAdd = mouseX >= qx && mouseX < qx + qw && mouseY >= addY && mouseY < addY + 16;
        drawGtsPill(context, bridge, uiCanvas, qx, addY, qw, 16, 4.5f,
                canAdd ? (hovAdd ? 0xFF1F6E43 : 0xFF165031) : COLOR_PILL_DARK,
                canAdd ? COLOR_GREEN : COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "+ Ajouter l'alerte",
                qx + 34, addY + 5, 0.70f, canAdd ? COLOR_WHITE : COLOR_MUTED, true);

        // Liste des alertes
        List<GtsPriceAlert> alerts = PokeStonksGtsAlertManager.getAlerts();
        int listY = addY + 21;
        int listH = colY + colH - 6 - listY;
        int rowH = 22;
        int maxRows = Math.max(1, listH / (rowH + 2));
        if (alertScroll > Math.max(0, alerts.size() - maxRows)) {
            alertScroll = Math.max(0, alerts.size() - maxRows);
        }

        if (alerts.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Aucune alerte configurée.", qx + 4, listY + 6, 0.66f, COLOR_MUTED, true);
        } else {
            int ry = listY;
            for (int i = alertScroll; i < Math.min(alerts.size(), alertScroll + maxRows); i++) {
                GtsPriceAlert a = alerts.get(i);
                drawGtsPill(context, bridge, uiCanvas, qx, ry, qw, rowH, 4.0f, COLOR_PILL_DARK,
                        a.enabled ? COLOR_GREEN : COLOR_PILL_BORDER);

                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, a.query, qw - 48),
                        qx + 5, ry + 3, 0.70f, a.enabled ? COLOR_WHITE : COLOR_MUTED, true);
                String sub = "≤ " + PokeStonksGtsAlertManager.formatMoney(a.maxPrice) + (a.unitPriceMode ? "/u" : " lot");
                drawScaledText(context, this.textRenderer, sub, qx + 5, ry + 12, 0.62f,
                        a.enabled ? COLOR_GOLD : COLOR_MUTED, true);

                // Toggle ON/OFF
                int togX = qx + qw - 38;
                drawGtsPill(context, bridge, uiCanvas, togX, ry + 4, 20, 14, 3.0f,
                        a.enabled ? 0xFF165031 : 0xFF3A1A1E, a.enabled ? COLOR_GREEN : COLOR_RED_URGENT);
                drawScaledText(context, this.textRenderer, a.enabled ? "ON" : "OFF",
                        togX + (a.enabled ? 4 : 2), ry + 8, 0.58f, COLOR_WHITE, true);

                // Supprimer
                int delX = qx + qw - 15;
                drawGtsPill(context, bridge, uiCanvas, delX, ry + 4, 13, 14, 3.0f, 0xFF5A1820, COLOR_RED_URGENT);
                drawScaledText(context, this.textRenderer, "✕", delX + 4, ry + 8, 0.60f, COLOR_WHITE, true);

                ry += rowH + 2;
            }
        }

        // =====================================================================
        // Colonne Droite : Onglets [Achat-Revente (Flips 30j)] / [Bilan & Historique]
        // =====================================================================
        drawGtsPill(context, bridge, uiCanvas, rightX, colY, rightW, colH, 6.0f, COLOR_PILL_BG, COLOR_PILL_BORDER);

        int tabW = (rightW - 16) / 2;
        int tabY = colY + 5;
        List<GtsFlipOpportunity> flips = PokeStonksGtsAlertManager.getFlipOpportunities();
        String flipTabLbl = "★ Achat-Revente (" + flips.size() + ")";
        drawGtsPill(context, bridge, uiCanvas, rightX + 6, tabY, tabW, 14, 4.0f,
                rightTab == 0 ? 0xFF1A4272 : COLOR_PILL_DARK, rightTab == 0 ? COLOR_GREEN : COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, flipTabLbl, rightX + 12, tabY + 4, 0.64f,
                rightTab == 0 ? COLOR_GREEN : COLOR_SUBTEXT, true);

        drawGtsPill(context, bridge, uiCanvas, rightX + 10 + tabW, tabY, tabW, 14, 4.0f,
                rightTab == 1 ? 0xFF1A4272 : COLOR_PILL_DARK, rightTab == 1 ? COLOR_GOLD : COLOR_PILL_BORDER);
        drawScaledText(context, this.textRenderer, "Bilan & Historique", rightX + 16 + tabW, tabY + 4, 0.64f,
                rightTab == 1 ? COLOR_GOLD : COLOR_SUBTEXT, true);

        if (rightTab == 0) {
            int fHeaderY = tabY + 18;
            drawScaledText(context, this.textRenderer, "Meilleures affaires rentables (vs Moyenne 30j)",
                    rightX + 8, fHeaderY, 0.64f, COLOR_GOLD, true);

            int fListY = fHeaderY + 11;
            int fListH = colY + colH - 6 - fListY;
            int fRowH = 24;
            int maxFlips = Math.max(1, fListH / (fRowH + 2));
            if (flipScroll > Math.max(0, flips.size() - maxFlips)) {
                flipScroll = Math.max(0, flips.size() - maxFlips);
            }

            if (flips.isEmpty()) {
                drawScaledText(context, this.textRenderer, "Ouvre le GTS et parcours les pages pour scanner",
                        rightX + 8, fListY + 10, 0.64f, COLOR_MUTED, true);
                drawScaledText(context, this.textRenderer, "les offres vendues >= 15% sous la moyenne 30j.",
                        rightX + 8, fListY + 20, 0.64f, COLOR_MUTED, true);
            } else {
                int fy = fListY;
                for (int i = flipScroll; i < Math.min(flips.size(), flipScroll + maxFlips); i++) {
                    GtsFlipOpportunity fl = flips.get(i);
                    int bCol = fl.roiPct() >= 40.0 ? COLOR_GREEN : COLOR_GOLD;
                    drawGtsPill(context, bridge, uiCanvas, rightX + 6, fy, rightW - 12, fRowH, 4.0f, COLOR_PILL_DARK, bCol);

                    String gainStr = "+" + PokeStonksGtsAlertManager.formatMoney(fl.totalProfit())
                            + " (+" + Math.round(fl.roiPct()) + "%)";
                    int gw = Math.round(this.textRenderer.getWidth(gainStr) * 0.64f);
                    String title = fl.displayName() + (fl.quantity() > 1 ? " x" + fl.quantity() : "");
                    drawScaledText(context, this.textRenderer, truncate(this.textRenderer, title, rightW - 28 - gw),
                            rightX + 11, fy + 4, 0.68f, COLOR_WHITE, true);
                    drawScaledText(context, this.textRenderer, gainStr,
                            rightX + rightW - 12 - gw, fy + 4, 0.64f, bCol, true);

                    String sub = "Achat: " + PokeStonksGtsAlertManager.formatMoney(fl.buyUnitPrice())
                            + "/u → Moy 30j: " + PokeStonksGtsAlertManager.formatMoney(fl.avg30dPrice()) + "/u";
                    drawScaledText(context, this.textRenderer, truncate(this.textRenderer, sub, rightW - 22),
                            rightX + 11, fy + 14, 0.58f, COLOR_SUBTEXT, true);
                    fy += fRowH + 2;
                }
            }
            return;
        }

        // Bilan financier (Onglet 1)
        double earned = PokeStonksGtsAlertManager.getTotalEarned();
        double spent = PokeStonksGtsAlertManager.getTotalSpent();
        double net = earned - spent;

        int sumY = tabY + 18;
        drawGtsPill(context, bridge, uiCanvas, rightX + 6, sumY, rightW - 12, 24, 4.5f, COLOR_PILL_DARK, COLOR_GOLD);
        drawScaledText(context, this.textRenderer, "Gagné: +" + PokeStonksGtsAlertManager.formatMoney(earned),
                rightX + 12, sumY + 4, 0.68f, COLOR_GREEN, true);
        drawScaledText(context, this.textRenderer, "Dépensé: -" + PokeStonksGtsAlertManager.formatMoney(spent),
                rightX + 12, sumY + 14, 0.68f, COLOR_RED_URGENT, true);
        String netStr = "Net: " + (net >= 0 ? "+" : "") + PokeStonksGtsAlertManager.formatMoney(net);
        int nw = Math.round(this.textRenderer.getWidth(netStr) * 0.72f);
        drawScaledText(context, this.textRenderer, netStr, rightX + rightW - 14 - nw, sumY + 9, 0.72f,
                net >= 0 ? COLOR_GREEN : COLOR_RED_URGENT, true);

        // Bonnes affaires récentes (détectées dans le GTS)
        int dealsY = sumY + 29;
        drawScaledText(context, this.textRenderer, "Bonnes affaires repérées (GTS)",
                rightX + 8, dealsY, 0.70f, COLOR_GOLD, true);
        List<GtsDealHit> deals = PokeStonksGtsAlertManager.getRecentDeals();
        int dy = dealsY + 11;
        if (deals.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Ouvre le GTS avec des alertes actives pour scanner.",
                    rightX + 8, dy + 2, 0.62f, COLOR_MUTED, true);
            dy += 16;
        } else {
            int shownDeals = Math.min(3, deals.size());
            for (int i = 0; i < shownDeals; i++) {
                GtsDealHit d = deals.get(i);
                drawGtsPill(context, bridge, uiCanvas, rightX + 6, dy, rightW - 12, 16, 4.0f, COLOR_PILL_DARK, COLOR_GREEN);
                String leftTxt = "★ " + d.displayName() + " (x" + d.quantity() + ")";
                String rightTxt = PokeStonksGtsAlertManager.formatMoney(d.unitPrice()) + "/u";
                int rtw = Math.round(this.textRenderer.getWidth(rightTxt) * 0.64f);
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, leftTxt, rightW - 28 - rtw),
                        rightX + 11, dy + 5, 0.64f, COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer, rightTxt, rightX + rightW - 12 - rtw, dy + 5, 0.64f, COLOR_GREEN, true);
                dy += 18;
            }
        }

        // Historique Achats & Ventes
        int txHeaderY = dy + 4;
        drawScaledText(context, this.textRenderer, "Historique Achats / Ventes",
                rightX + 8, txHeaderY, 0.70f, COLOR_GOLD, true);
        int clrX = rightX + rightW - 42;
        drawGtsPill(context, bridge, uiCanvas, clrX, txHeaderY - 2, 36, 12, 3.0f, 0xFF4A1820, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "Vider", clrX + 8, txHeaderY + 1, 0.60f, COLOR_WHITE, true);

        List<GtsTransaction> txs = PokeStonksGtsAlertManager.getTransactions();
        int txListY = txHeaderY + 13;
        int txListH = colY + colH - 6 - txListY;
        int txRowH = 16;
        int maxTxRows = Math.max(1, txListH / (txRowH + 2));
        if (txScroll > Math.max(0, txs.size() - maxTxRows)) {
            txScroll = Math.max(0, txs.size() - maxTxRows);
        }

        if (txs.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Aucune transaction GTS enregistrée pour l'instant.",
                    rightX + 8, txListY + 6, 0.64f, COLOR_MUTED, true);
        } else {
            int ty = txListY;
            for (int i = txScroll; i < Math.min(txs.size(), txScroll + maxTxRows); i++) {
                GtsTransaction tx = txs.get(i);
                drawGtsPill(context, bridge, uiCanvas, rightX + 6, ty, rightW - 12, txRowH, 3.5f,
                        COLOR_PILL_DARK, tx.sale() ? COLOR_GREEN : COLOR_RED_URGENT);
                String amt = (tx.sale() ? "+" : "-") + PokeStonksGtsAlertManager.formatMoney(tx.amount());
                int aw = Math.round(this.textRenderer.getWidth(amt) * 0.64f);
                String left = "[" + tx.timeLabel() + "] " + tx.label();
                drawScaledText(context, this.textRenderer, truncate(this.textRenderer, left, rightW - 28 - aw),
                        rightX + 11, ty + 5, 0.64f, COLOR_WHITE, true);
                drawScaledText(context, this.textRenderer, amt, rightX + rightW - 12 - aw, ty + 5, 0.64f,
                        tx.sale() ? COLOR_GREEN : COLOR_RED_URGENT, true);
                ty += txRowH + 2;
            }
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);

        int winW = Math.min(this.width - 16, 436);
        int winH = Math.min(this.height - 16, 272);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        int closeX = wx + winW - 24;
        int closeY = wy + 8;
        if (mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14) {
            this.close();
            return true;
        }

        int colY = wy + 28;
        int colH = winH - 34;
        int leftW = 166;
        int rightX = wx + 6 + leftW + 6;
        int rightW = winW - 18 - leftW;

        int qx = wx + 12;
        int qy = colY + 18;
        int qw = leftW - 12;
        if (mouseX >= qx && mouseX < qx + qw && mouseY >= qy && mouseY < qy + 16) {
            activeField = 0;
            return true;
        }

        int py = qy + 20;
        int pw = qw - 48;
        if (mouseX >= qx && mouseX < qx + pw && mouseY >= py && mouseY < py + 16) {
            activeField = 1;
            return true;
        }
        int modeX = qx + pw + 4;
        if (mouseX >= modeX && mouseX < modeX + 44 && mouseY >= py && mouseY < py + 16) {
            unitPriceMode = !unitPriceMode;
            return true;
        }

        int addY = py + 20;
        if (mouseX >= qx && mouseX < qx + qw && mouseY >= addY && mouseY < addY + 16) {
            double maxPrice = parsePositivePrice(priceDraft);
            if (!queryDraft.isBlank() && maxPrice > 0.0) {
                PokeStonksGtsAlertManager.addAlert(queryDraft.trim(), maxPrice, unitPriceMode);
                queryDraft = "";
                priceDraft = "";
                activeField = 0;
            }
            return true;
        }

        // Clic sur les alertes
        List<GtsPriceAlert> alerts = PokeStonksGtsAlertManager.getAlerts();
        int listY = addY + 21;
        int listH = colY + colH - 6 - listY;
        int rowH = 22;
        int maxRows = Math.max(1, listH / (rowH + 2));
        int ry = listY;
        for (int i = alertScroll; i < Math.min(alerts.size(), alertScroll + maxRows); i++) {
            GtsPriceAlert a = alerts.get(i);
            int togX = qx + qw - 38;
            int delX = qx + qw - 15;
            if (mouseY >= ry + 4 && mouseY < ry + 18) {
                if (mouseX >= togX && mouseX < togX + 20) {
                    PokeStonksGtsAlertManager.toggleAlert(a.id);
                    return true;
                }
                if (mouseX >= delX && mouseX < delX + 13) {
                    PokeStonksGtsAlertManager.removeAlert(a.id);
                    return true;
                }
            }
            ry += rowH + 2;
        }

        // Clic sur onglets colonne droite
        int tabW = (rightW - 16) / 2;
        int tabY = colY + 5;
        if (mouseY >= tabY && mouseY < tabY + 14) {
            if (mouseX >= rightX + 6 && mouseX < rightX + 6 + tabW) {
                rightTab = 0;
                return true;
            }
            if (mouseX >= rightX + 10 + tabW && mouseX < rightX + 10 + tabW * 2) {
                rightTab = 1;
                return true;
            }
        }

        // Clic sur Vider l'historique (onglet 1)
        if (rightTab == 1) {
            List<GtsDealHit> deals = PokeStonksGtsAlertManager.getRecentDeals();
            int dealsH = deals.isEmpty() ? 16 : Math.min(3, deals.size()) * 18;
            int txHeaderY = tabY + 18 + 29 + 11 + dealsH + 4;
            int clrX = rightX + rightW - 42;
            if (mouseX >= clrX && mouseX < clrX + 36 && mouseY >= txHeaderY - 2 && mouseY < txHeaderY + 10) {
                PokeStonksGtsAlertManager.clearTransactions();
                txScroll = 0;
                return true;
            }
        }

        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        int winW = Math.min(this.width - 16, 436);
        int wx = (this.width - winW) / 2;
        if (mouseX < wx + 178) {
            alertScroll = Math.max(0, alertScroll + (verticalAmount > 0 ? -1 : 1));
        } else if (rightTab == 0) {
            flipScroll = Math.max(0, flipScroll + (verticalAmount > 0 ? -1 : 1));
        } else {
            txScroll = Math.max(0, txScroll + (verticalAmount > 0 ? -1 : 1));
        }
        return true;
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (chr >= 32 && chr != 127) {
            if (activeField == 0 && queryDraft.length() < 32) {
                queryDraft += chr;
                return true;
            }
            if (activeField == 1 && priceDraft.length() < 12 && (Character.isDigit(chr) || chr == '.' || chr == ',')) {
                priceDraft += chr;
                return true;
            }
        }
        return super.charTyped(chr, modifiers);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            this.close();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            activeField = (activeField == 0) ? 1 : 0;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            if (activeField == 0 && !queryDraft.isEmpty()) {
                queryDraft = queryDraft.substring(0, queryDraft.length() - 1);
            } else if (activeField == 1 && !priceDraft.isEmpty()) {
                priceDraft = priceDraft.substring(0, priceDraft.length() - 1);
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            double maxPrice = parsePositivePrice(priceDraft);
            if (!queryDraft.isBlank() && maxPrice > 0.0) {
                PokeStonksGtsAlertManager.addAlert(queryDraft.trim(), maxPrice, unitPriceMode);
                queryDraft = "";
                priceDraft = "";
                activeField = 0;
            } else {
                activeField = (activeField == 0) ? 1 : 0;
            }
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        if (this.client != null) {
            this.client.setScreen(this.parent);
        }
    }

    private static double parsePositivePrice(String raw) {
        if (raw == null || raw.isBlank()) return 0.0;
        try {
            double val = Double.parseDouble(raw.replace(',', '.').trim());
            return Double.isFinite(val) && val > 0.0 ? val : 0.0;
        } catch (NumberFormatException ignored) {
            return 0.0;
        }
    }
}
