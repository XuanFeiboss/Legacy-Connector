package net.minecraftforge.fml.relauncher;

import java.util.Map;
import java.util.concurrent.Callable;

/** Forge 1.12.2 {@code IFMLCallHook} shim: the coremod call hook a {@code getSetupClass()} class implements. */
public interface IFMLCallHook extends Callable<Void> {
    void injectData(Map<String, Object> data);
}
