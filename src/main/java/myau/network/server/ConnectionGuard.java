package myau.network.server;

import myau.module.ModuleManager;

/** Temporarily stops runtime actions without saving a temporary disabled profile. Client thread only. */
public final class ConnectionGuard {
    private final ModuleManager modules;
    private boolean waiting, joined;
    private volatile String brand="vanilla";
    private volatile Object network;
    private long attempt;
    public ConnectionGuard(ModuleManager modules) { this.modules=modules; }
    public long prepare(ConnectionOptions options) {
        attempt++; network=null;
        brand=options.brand(); joined=false; waiting=options.autoAntibot();
        suspend(waiting);
        return attempt;
    }
    public void attached(Object next) { network=next; }
    public void disconnected(Object old) { if (network==old) { network=null; brand="vanilla"; finish(); } }
    public void abort(long token) { if (token==attempt) { brand="vanilla"; finish(); } }
    public void joined() { if(joined)worldChanged();else joined=true; }
    public void worldChanged() { if(waiting && joined) finish(); }
    public void finish() { waiting=false; joined=false; suspend(false); }
    private void suspend(boolean value) {
        try { modules.setConnectionSuspended(value); }
        catch (RuntimeException failure) { org.apache.logging.log4j.LogManager.getLogger("Myaulex-Connection").error("A module lifecycle callback failed during connection suspension",failure); }
    }
    public boolean waiting() { return waiting; }
    public String brand() { return brand; }
}
