package net.minecraft.client;

public class ClientBrandRetriever
{
    public static String getClientModName()
    {
        return myau.Myau.connectionGuard() == null ? "vanilla" : myau.Myau.connectionGuard().brand();
    }
}
