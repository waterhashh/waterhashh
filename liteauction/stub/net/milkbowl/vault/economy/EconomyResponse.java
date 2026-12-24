package net.milkbowl.vault.economy;
public class EconomyResponse {
    public final double amount; public final double balance; public final String errorMessage;
    public EconomyResponse(double a,double b,Object t,String e){amount=a;balance=b;errorMessage=e;}
    public boolean transactionSuccess(){return false;}
}
