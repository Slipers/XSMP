package fr.slipers.xsmp.proxy;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import org.slf4j.Logger;

import java.nio.file.Path;

/**
 * XSMP sur le proxy Velocity : le même XSMP.jar que sur le lobby et le SMP (Velocity lit velocity-plugin.json,
 * Paper lit plugin.yml). Aucune classe Bukkit n'est chargée ici. Tout le travail est dans {@link ProxyHub}.
 */
public final class XsmpVelocity {

    private final ProxyServer proxy;
    private final Logger logger;
    private final Path dataDir;
    private ProxyHub hub;

    @Inject
    public XsmpVelocity(ProxyServer proxy, Logger logger, @DataDirectory Path dataDir) {
        this.proxy = proxy;
        this.logger = logger;
        this.dataDir = dataDir;
    }

    @Subscribe
    public void onInit(ProxyInitializeEvent event) {
        hub = new ProxyHub(this, proxy, logger, dataDir);
        hub.start();
        proxy.getEventManager().register(this, hub);
    }

    @Subscribe
    public void onShutdown(ProxyShutdownEvent event) {
        if (hub != null) {
            hub.shutdown();
        }
    }
}
