package com.pokeisland.gts.data;

import java.util.Objects;

/**
 * Représente une offre individuelle extraite de la grille centrale du GTS de PokeIsland.
 * Le prix unitaire est systématiquement calculé via (totalPrice / quantity) à la construction.
 */
public final class GtsListing {

    private final String listingUid;
    private final NormalizedKey key;
    private final String displayName;
    private final double totalPrice;
    private final int quantity;
    private final double unitPrice;

    // Coordonnées de rendu à l'écran de la carte d'annonce dans la grille centrale
    private final int x;
    private final int y;
    private final int width;
    private final int height;

    public GtsListing(
            String listingUid,
            NormalizedKey key,
            String displayName,
            double totalPrice,
            int quantity,
            int x,
            int y,
            int width,
            int height
    ) {
        this.key = Objects.requireNonNull(key, "key ne peut pas être null");
        this.displayName = (displayName == null || displayName.isBlank()) ? key.getValue() : displayName.trim();
        this.totalPrice = Math.max(0.0, totalPrice);
        this.quantity = Math.max(1, quantity);
        // Calcul obligatoire du prix unitaire : prixTotal / quantite
        this.unitPrice = this.totalPrice / (double) this.quantity;
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;

        // Si l'écran GTS ne fournit pas d'UUID d'offre explicite, on génère une empreinte stable pour l'écran courant
        if (listingUid == null || listingUid.isBlank()) {
            this.listingUid = key.getValue() + "#" + Math.round(this.totalPrice) + "x" + this.quantity + "@" + x + "," + y;
        } else {
            this.listingUid = listingUid;
        }
    }

    /**
     * Vérifie si le curseur (mouseX, mouseY) survole cette carte d'annonce.
     */
    public boolean isHovered(double mouseX, double mouseY) {
        return mouseX >= this.x
                && mouseX <= (this.x + this.width)
                && mouseY >= this.y
                && mouseY <= (this.y + this.height);
    }

    public String getListingUid() {
        return listingUid;
    }

    public NormalizedKey getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public double getTotalPrice() {
        return totalPrice;
    }

    public int getQuantity() {
        return quantity;
    }

    public double getUnitPrice() {
        return unitPrice;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }
}
