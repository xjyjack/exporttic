package exporttic;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import org.apache.logging.log4j.Logger;

@Mod(
        modid = ExportTic.MODID,
        name = ExportTic.NAME,
        version = ExportTic.VERSION,
        dependencies = "required-after:tconstruct",
        useMetadata = true
)
public class ExportTic {

    public static final String MODID = "exporttic";
    public static final String NAME = "Tinkers Material Exporter";
    public static final String VERSION = "1.0.0";

    public static Logger logger;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        logger = event.getModLog();
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new CommandExportTicMaterial());
        event.registerServerCommand(new CommandExportTicTrait());
    }
}
