package com.pokeisland.gts.ui;

import com.pokeisland.gts.hud.PokeStonksPmManager;
import com.pokeisland.gts.hud.PokeStonksPmManager.PmConversation;
import com.pokeisland.gts.hud.PokeStonksPmManager.PmMessage;
import com.pokeisland.gts.ui.PokeStonksInGameHud.HudCanvasBridge;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.network.PlayerListEntry;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.pokeisland.gts.ui.PokeStonksInGameHud.*;

/**
 * Écran de Messagerie Privée PokéStonks :
 * - Liste des conversations à gauche (+ bouton Nouveau pour choisir un joueur en ligne ou taper un pseudo)
 * - Historique en bulles à droite + barre de saisie directe (envoie /msg <pseudo> <message>)
 */
public class PokeStonksPmScreen extends Screen {

    private final Screen parent;
    private String selectedPeer;
    private String messageDraft = "";
    private boolean messageFocused = true;

    private boolean addingNewPeer = false;
    private String newPeerDraft = "";

    private int convScroll = 0;
    private int msgScroll = 0;

    public PokeStonksPmScreen(Screen parent) {
        this(parent, null);
    }

    public PokeStonksPmScreen(Screen parent, String initialPeer) {
        super(Text.literal("PokéStonks - Messagerie"));
        this.parent = parent;
        if (initialPeer != null && !initialPeer.isBlank()) {
            PokeStonksPmManager.getOrCreateConversation(initialPeer.trim());
            this.selectedPeer = initialPeer.trim();
            PokeStonksPmManager.markRead(this.selectedPeer);
        } else {
            List<PmConversation> list = PokeStonksPmManager.getConversationsSorted();
            if (!list.isEmpty()) {
                this.selectedPeer = list.get(0).peerName;
                PokeStonksPmManager.markRead(this.selectedPeer);
            }
        }
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        context.fill(0, 0, this.width, this.height, 0x77041022);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.renderBackground(context, mouseX, mouseY, delta);

        int winW = Math.min(this.width - 20, 410);
        int winH = Math.min(this.height - 20, 260);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        HudCanvasBridge bridge = PokeStonksInGameHud.getCanvasBridge();
        Object uiCanvas = bridge.isValid() ? bridge.createCanvas(context) : null;
        PokeStonksTheme theme = PokeStonksTheme.current();

        drawGtsWindowPanel(context, bridge, uiCanvas, wx, wy, winW, winH, 9.0f);

        // Barre de titre
        drawGtsPill(context, bridge, uiCanvas, wx + 6, wy + 6, winW - 12, 18, 5.0f, COLOR_PILL_DARK, theme.accent);
        drawScaledText(context, this.textRenderer, "✉ MESSAGERIE PRIVÉE POKÉSTONKS", wx + 12, wy + 11, 0.82f, theme.accent, true);

        int closeX = wx + winW - 24;
        int closeY = wy + 8;
        boolean hovClose = mouseX >= closeX && mouseX < closeX + 14 && mouseY >= closeY && mouseY < closeY + 14;
        context.fill(closeX, closeY, closeX + 14, closeY + 14, hovClose ? 0xFF8C232E : 0xFF631820);
        drawRectBorder(context, closeX, closeY, 14, 14, COLOR_RED_URGENT);
        drawScaledText(context, this.textRenderer, "✕", closeX + 4, closeY + 4, 0.75f, COLOR_WHITE, true);

        // Colonne gauche : Conversations
        int leftW = 122;
        int colY = wy + 28;
        int colH = winH - 34;
        drawGtsPill(context, bridge, uiCanvas, wx + 6, colY, leftW, colH, 5.5f, theme.pillBg, theme.pillBorder);

        drawScaledText(context, this.textRenderer, "Conversations", wx + 12, colY + 6, 0.76f, COLOR_WHITE, true);
        int newBtnX = wx + 6 + leftW - 22;
        int newBtnY = colY + 4;
        boolean hovNew = mouseX >= newBtnX && mouseX < newBtnX + 16 && mouseY >= newBtnY && mouseY < newBtnY + 12;
        context.fill(newBtnX, newBtnY, newBtnX + 16, newBtnY + 12, addingNewPeer ? theme.accent : (hovNew ? 0xFF1760B8 : theme.pillDark));
        drawRectBorder(context, newBtnX, newBtnY, 16, 12, theme.accent);
        drawScaledText(context, this.textRenderer, "+", newBtnX + 5.5f, newBtnY + 2.5f, 0.78f,
                addingNewPeer ? theme.accentTextDark : theme.accent, !addingNewPeer);

        if (addingNewPeer) {
            renderNewPeerPicker(context, theme, wx + 10, colY + 20, leftW - 8, colH - 24, mouseX, mouseY);
        } else {
            renderConversationList(context, bridge, uiCanvas, theme, wx + 10, colY + 20, leftW - 8, colH - 24, mouseX, mouseY);
        }

        // Colonne droite : Discussion active
        int rightX = wx + 6 + leftW + 6;
        int rightW = winW - leftW - 18;
        drawGtsPill(context, bridge, uiCanvas, rightX, colY, rightW, colH, 5.5f, theme.pillBg, theme.pillBorder);

        if (selectedPeer == null || selectedPeer.isBlank()) {
            drawScaledText(context, this.textRenderer, "Sélectionne un joueur ou clique sur [+]",
                    rightX + 14, colY + colH / 2 - 4, 0.78f, theme.muted, true);
            return;
        }

        // En-tête discussion
        drawGtsPill(context, bridge, uiCanvas, rightX + 4, colY + 4, rightW - 8, 16, 4.5f, theme.pillDark, theme.accent);
        drawScaledText(context, this.textRenderer, "💬 " + selectedPeer, rightX + 10, colY + 8.5f, 0.80f, COLOR_WHITE, true);

        // Messages
        PmConversation conv = PokeStonksPmManager.getOrCreateConversation(selectedPeer);
        List<PmMessage> msgs = conv != null ? conv.messages : List.of();
        int msgTop = colY + 24;
        int msgBottom = colY + colH - 26;
        int availH = msgBottom - msgTop;

        context.draw();
        context.enableScissor(rightX + 4, msgTop, rightX + rightW - 4, msgBottom);

        if (msgs.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Aucun message. Écris ci-dessous !",
                    rightX + 12, msgTop + 10, 0.74f, theme.muted, true);
        } else {
            int maxBubbleW = rightW - 36;
            List<List<String>> wrappedList = new ArrayList<>(msgs.size());
            int totalH = 0;
            for (PmMessage pm : msgs) {
                List<String> lines = wrapText(pm.text(), maxBubbleW - 12);
                wrappedList.add(lines);
                totalH += 10 + lines.size() * 9 + 4;
            }
            int maxScroll = Math.max(0, totalH - availH);
            msgScroll = Math.max(0, Math.min(maxScroll, msgScroll));

            int cy = msgTop + 2 - (maxScroll - msgScroll);
            for (int i = 0; i < msgs.size(); i++) {
                PmMessage pm = msgs.get(i);
                List<String> lines = wrappedList.get(i);
                int bh = 8 + lines.size() * 9;
                int maxLineW = this.textRenderer.getWidth(pm.timeLabel());
                for (String ln : lines) {
                    maxLineW = Math.max(maxLineW, Math.round(this.textRenderer.getWidth(ln) * 0.76f));
                }
                int bw = Math.min(maxBubbleW, Math.max(46, maxLineW + 14));
                int bx = pm.outgoing() ? (rightX + rightW - 8 - bw) : (rightX + 8);

                if (cy + bh >= msgTop && cy <= msgBottom) {
                    int bBg = pm.outgoing() ? theme.pillBg : theme.pillDark;
                    int bBorder = pm.outgoing() ? theme.accent : theme.pillBorder;
                    context.fill(bx, cy, bx + bw, cy + bh, bBg);
                    drawRectBorder(context, bx, cy, bw, bh, bBorder);
                    for (int li = 0; li < lines.size(); li++) {
                        drawScaledText(context, this.textRenderer, lines.get(li), bx + 5, cy + 4 + li * 9, 0.76f, COLOR_WHITE, true);
                    }
                    int tw = Math.round(this.textRenderer.getWidth(pm.timeLabel()) * 0.58f);
                    drawScaledText(context, this.textRenderer, pm.timeLabel(), bx + bw - tw - 4, cy + bh - 7, 0.58f, theme.muted, false);
                }
                cy += bh + 4;
            }
        }
        context.draw();
        context.disableScissor();

        // Zone de saisie + Bouton Envoyer
        int inX = rightX + 5;
        int inY = colY + colH - 21;
        int sendW = 48;
        int inW = rightW - 14 - sendW;
        context.fill(inX, inY, inX + inW, inY + 16, 0xEE061936);
        drawRectBorder(context, inX, inY, inW, 16, messageFocused ? theme.accent : theme.pillBorder);

        if (messageDraft.isEmpty() && !messageFocused) {
            drawScaledText(context, this.textRenderer, "Répondre à " + selectedPeer + "...", inX + 5, inY + 5, 0.72f, theme.muted, false);
        } else {
            String cur = (messageFocused && (System.currentTimeMillis() / 500L) % 2L == 0L) ? "_" : "";
            String vis = messageDraft + cur;
            while (Math.round(this.textRenderer.getWidth(vis) * 0.74f) > inW - 10 && vis.length() > 1) {
                vis = vis.substring(1);
            }
            drawScaledText(context, this.textRenderer, vis, inX + 5, inY + 5, 0.74f, COLOR_WHITE, false);
        }

        int sendX = inX + inW + 4;
        boolean hovSend = mouseX >= sendX && mouseX < sendX + sendW && mouseY >= inY && mouseY < inY + 16;
        context.fill(sendX, inY, sendX + sendW, inY + 16, hovSend ? 0xFFFFF078 : theme.accent);
        drawRectBorder(context, sendX, inY, sendW, 16, theme.accentBottom);
        int swTxt = Math.round(this.textRenderer.getWidth("Envoyer") * 0.72f);
        drawScaledText(context, this.textRenderer, "Envoyer", sendX + (sendW - swTxt) / 2.0f, inY + 5, 0.72f, theme.accentTextDark, false);
    }

    private void renderConversationList(
            DrawContext context, HudCanvasBridge bridge, Object uiCanvas, PokeStonksTheme theme,
            int x, int y, int w, int h, int mx, int my
    ) {
        List<PmConversation> convs = PokeStonksPmManager.getConversationsSorted();
        if (convs.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Aucun MP reçu.", x + 4, y + 8, 0.72f, theme.muted, true);
            drawScaledText(context, this.textRenderer, "Clique sur [+] pour", x + 4, y + 20, 0.68f, theme.muted, true);
            drawScaledText(context, this.textRenderer, "écrire à un joueur.", x + 4, y + 30, 0.68f, theme.muted, true);
            return;
        }
        int rowH = 24;
        int maxRows = Math.max(1, h / (rowH + 2));
        convScroll = Math.max(0, Math.min(Math.max(0, convs.size() - maxRows), convScroll));
        for (int i = 0; i < Math.min(maxRows, convs.size() - convScroll); i++) {
            PmConversation c = convs.get(convScroll + i);
            int ry = y + i * (rowH + 2);
            boolean sel = selectedPeer != null && selectedPeer.equalsIgnoreCase(c.peerName);
            boolean hov = mx >= x && mx < x + w && my >= ry && my < ry + rowH;
            int bg = sel ? 0xEB15549E : (hov ? theme.pillBg : theme.pillDark);
            int border = sel ? theme.accent : (c.unreadCount > 0 ? COLOR_GREEN : theme.pillBorder);
            drawGtsPill(context, bridge, uiCanvas, x, ry, w, rowH, 4.0f, bg, border);

            String unreadTag = c.unreadCount > 0 ? ("(" + c.unreadCount + ")") : "";
            int uw = unreadTag.isEmpty() ? 0 : Math.round(this.textRenderer.getWidth(unreadTag) * 0.66f);
            if (!unreadTag.isEmpty()) {
                drawScaledText(context, this.textRenderer, unreadTag, x + w - uw - 4, ry + 4, 0.66f, COLOR_GREEN, true);
            }
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, c.peerName, w - uw - 10),
                    x + 4, ry + 3.5f, 0.74f, sel ? theme.accent : COLOR_WHITE, true);

            PmMessage last = c.getLastMessage();
            String preview = last != null ? ((last.outgoing() ? "Moi: " : "") + last.text()) : "";
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, preview, w - 8),
                    x + 4, ry + 13.5f, 0.64f, theme.muted, true);
        }
    }

    private void renderNewPeerPicker(DrawContext context, PokeStonksTheme theme, int x, int y, int w, int h, int mx, int my) {
        context.fill(x, y, x + w, y + 15, 0xEE061936);
        drawRectBorder(context, x, y, w, 15, theme.accent);
        if (newPeerDraft.isEmpty()) {
            drawScaledText(context, this.textRenderer, "Pseudo joueur...", x + 4, y + 4.5f, 0.70f, theme.muted, false);
        } else {
            String cur = (System.currentTimeMillis() / 500L) % 2L == 0L ? "_" : "";
            drawScaledText(context, this.textRenderer, newPeerDraft + cur, x + 4, y + 4.5f, 0.72f, COLOR_WHITE, false);
        }

        List<String> online = getFilteredOnlinePlayers(newPeerDraft);
        int py = y + 19;
        int maxRows = Math.max(1, (h - 20) / 15);
        for (int i = 0; i < Math.min(maxRows, online.size()); i++) {
            String name = online.get(i);
            int ry = py + i * 15;
            boolean hov = mx >= x && mx < x + w && my >= ry && my < ry + 13;
            context.fill(x, ry, x + w, ry + 13, hov ? 0xFF1760B8 : theme.pillDark);
            drawRectBorder(context, x, ry, w, 13, hov ? theme.accent : theme.pillBorder);
            drawScaledText(context, this.textRenderer, truncate(this.textRenderer, name, w - 8), x + 4, ry + 3.5f, 0.70f, COLOR_WHITE, true);
        }
    }

    private List<String> getFilteredOnlinePlayers(String filter) {
        List<String> out = new ArrayList<>();
        if (this.client == null || this.client.getNetworkHandler() == null) return out;
        String self = this.client.player != null ? this.client.player.getName().getString() : "";
        String lowF = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        for (PlayerListEntry e : this.client.getNetworkHandler().getPlayerList()) {
            if (e.getProfile() == null || e.getProfile().getName() == null) continue;
            String n = e.getProfile().getName();
            if (n.equalsIgnoreCase(self)) continue;
            if (lowF.isEmpty() || n.toLowerCase(Locale.ROOT).contains(lowF)) {
                out.add(n);
            }
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    private List<String> wrapText(String text, int maxPx) {
        List<String> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            out.add("");
            return out;
        }
        String[] words = text.split(" ");
        StringBuilder cur = new StringBuilder();
        for (String w : words) {
            String test = cur.isEmpty() ? w : (cur + " " + w);
            if (Math.round(this.textRenderer.getWidth(test) * 0.76f) > maxPx && !cur.isEmpty()) {
                out.add(cur.toString());
                cur = new StringBuilder(w);
            } else {
                cur = new StringBuilder(test);
            }
        }
        if (!cur.isEmpty()) out.add(cur.toString());
        return out;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) return super.mouseClicked(mouseX, mouseY, button);
        int mx = (int) mouseX;
        int my = (int) mouseY;

        int winW = Math.min(this.width - 20, 410);
        int winH = Math.min(this.height - 20, 260);
        int wx = (this.width - winW) / 2;
        int wy = (this.height - winH) / 2;

        int closeX = wx + winW - 24;
        int closeY = wy + 8;
        if (mx >= closeX && mx < closeX + 14 && my >= closeY && my < closeY + 14) {
            this.close();
            return true;
        }

        int leftW = 122;
        int colY = wy + 28;
        int colH = winH - 34;

        int newBtnX = wx + 6 + leftW - 22;
        int newBtnY = colY + 4;
        if (mx >= newBtnX && mx < newBtnX + 16 && my >= newBtnY && my < newBtnY + 12) {
            addingNewPeer = !addingNewPeer;
            newPeerDraft = "";
            messageFocused = !addingNewPeer;
            return true;
        }

        if (mx >= wx + 6 && mx <= wx + 6 + leftW && my >= colY + 20 && my <= colY + colH) {
            int lx = wx + 10;
            int ly = colY + 20;
            int lw = leftW - 8;
            if (addingNewPeer) {
                List<String> online = getFilteredOnlinePlayers(newPeerDraft);
                int py = ly + 19;
                int maxRows = Math.max(1, (colH - 24 - 20) / 15);
                for (int i = 0; i < Math.min(maxRows, online.size()); i++) {
                    int ry = py + i * 15;
                    if (mx >= lx && mx < lx + lw && my >= ry && my < ry + 13) {
                        selectPeer(online.get(i));
                        return true;
                    }
                }
            } else {
                List<PmConversation> convs = PokeStonksPmManager.getConversationsSorted();
                int rowH = 24;
                int maxRows = Math.max(1, (colH - 24) / (rowH + 2));
                for (int i = 0; i < Math.min(maxRows, convs.size() - convScroll); i++) {
                    int ry = ly + i * (rowH + 2);
                    if (mx >= lx && mx < lx + lw && my >= ry && my < ry + rowH) {
                        selectPeer(convs.get(convScroll + i).peerName);
                        return true;
                    }
                }
            }
            return true;
        }

        int rightX = wx + 6 + leftW + 6;
        int rightW = winW - leftW - 18;
        int inX = rightX + 5;
        int inY = colY + colH - 21;
        int sendW = 48;
        int inW = rightW - 14 - sendW;
        int sendX = inX + inW + 4;

        if (selectedPeer != null && mx >= inX && mx < inX + inW && my >= inY && my < inY + 16) {
            messageFocused = true;
            addingNewPeer = false;
            return true;
        }
        if (selectedPeer != null && mx >= sendX && mx < sendX + sendW && my >= inY && my < inY + 16) {
            sendCurrentMessage();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private void selectPeer(String peer) {
        this.selectedPeer = peer;
        PokeStonksPmManager.markRead(peer);
        this.addingNewPeer = false;
        this.messageFocused = true;
        this.msgScroll = 0;
    }

    private void sendCurrentMessage() {
        if (selectedPeer == null || selectedPeer.isBlank() || messageDraft.isBlank()) return;
        PokeStonksPmManager.sendMessage(this.client, selectedPeer, messageDraft);
        messageDraft = "";
        msgScroll = 0;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double horizontalAmount, double verticalAmount) {
        if (verticalAmount != 0) {
            int winW = Math.min(this.width - 20, 410);
            int wx = (this.width - winW) / 2;
            if (mouseX < wx + 132) {
                convScroll = Math.max(0, convScroll + (verticalAmount < 0 ? 1 : -1));
            } else {
                msgScroll = Math.max(0, msgScroll + (verticalAmount > 0 ? 14 : -14));
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount);
    }

    @Override
    public boolean charTyped(char chr, int modifiers) {
        if (chr >= 32 && chr != 127) {
            if (addingNewPeer && newPeerDraft.length() < 20) {
                newPeerDraft += chr;
                return true;
            }
            if (messageFocused && selectedPeer != null && messageDraft.length() < 200) {
                messageDraft += chr;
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
        if (addingNewPeer) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !newPeerDraft.isEmpty()) {
                newPeerDraft = newPeerDraft.substring(0, newPeerDraft.length() - 1);
                return true;
            }
            if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && !newPeerDraft.isBlank()) {
                selectPeer(newPeerDraft.trim());
                return true;
            }
            return true;
        }
        if (messageFocused && selectedPeer != null) {
            if (keyCode == GLFW.GLFW_KEY_BACKSPACE && !messageDraft.isEmpty()) {
                messageDraft = messageDraft.substring(0, messageDraft.length() - 1);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                sendCurrentMessage();
                return true;
            }
            if ((modifiers & GLFW.GLFW_MOD_CONTROL) != 0 && keyCode == GLFW.GLFW_KEY_V && this.client != null && this.client.keyboard != null) {
                String clip = this.client.keyboard.getClipboard();
                if (clip != null && !clip.isEmpty()) {
                    messageDraft += clip.trim();
                    if (messageDraft.length() > 200) messageDraft = messageDraft.substring(0, 200);
                }
                return true;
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

    @Override
    public boolean shouldPause() {
        return false;
    }
}
