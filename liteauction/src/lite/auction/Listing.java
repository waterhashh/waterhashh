package lite.auction;

import org.bukkit.inventory.ItemStack;

import java.util.UUID;

public final class Listing {
    public final long id;
    public final UUID seller;
    public final String sellerName;
    public final ItemStack item;      // full stack as listed (amount = current amount)
    public final String material;
    public final String category;
    public int amount;
    public double price;              // total price for the current amount
    public final long created;
    public final long expires;
    public String status;

    public Listing(long id, UUID seller, String sellerName, ItemStack item, String material, String category,
                   int amount, double price, long created, long expires, String status) {
        this.id = id;
        this.seller = seller;
        this.sellerName = sellerName;
        this.item = item;
        this.material = material;
        this.category = category;
        this.amount = amount;
        this.price = price;
        this.created = created;
        this.expires = expires;
        this.status = status;
    }

    public double unitPrice() {
        return amount <= 0 ? price : price / amount;
    }

    public boolean expired(long now) {
        return expires <= now;
    }
}
