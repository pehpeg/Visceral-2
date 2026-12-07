package com.visceral2.core;

import net.minecraftforge.fml.relauncher.IFMLLoadingPlugin;

import java.util.Map;

/**
 * Loads one small hook into Minecraft's model parts (ModelRenderer.render), so Visceral 2 can turn a
 * part as it's drawn (hit reactions) and cut it where a limb came off. Nothing else is changed.
 */
@IFMLLoadingPlugin.Name("Visceral 2 core")
@IFMLLoadingPlugin.MCVersion("1.12.2")
@IFMLLoadingPlugin.SortingIndex(1001)
@IFMLLoadingPlugin.TransformerExclusions({"com.visceral2.core"})
public class VisceralCore implements IFMLLoadingPlugin {
    @Override
    public String[] getASMTransformerClass() {
        return new String[]{"com.visceral2.core.ModelHookTransformer"};
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {
    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }
}
