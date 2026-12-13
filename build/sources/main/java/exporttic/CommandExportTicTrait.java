package exporttic;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;

import java.io.File;

public class CommandExportTicTrait extends CommandBase {

    @Override
    public String getName() {
        return "exporttictrait";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/exporttictrait [language] - export every Tinkers' Construct trait id with its name and description";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        File runDir = server.getDataDirectory();
        try {
            String language = args.length > 0 ? args[0] : LangUtil.detectLanguage();
            TraitExporter.TraitResult result = TraitExporter.export(runDir, language);
            sender.sendMessage(new TextComponentString("[exporttic] Exported " + result.count
                    + " traits and " + result.reinforcements + " reinforcement entries in "
                    + result.language + "."));
            if (result.textures > 0) {
                sender.sendMessage(new TextComponentString("[exporttic] Textures: " + result.textures
                        + " files in " + new File(result.json.getParentFile(), "textures").getAbsolutePath()));
            }
            sender.sendMessage(new TextComponentString("[exporttic] JSON: " + result.json.getAbsolutePath()));
            if (result.txt != null && result.txt.isFile()) {
                sender.sendMessage(new TextComponentString("[exporttic] TXT: " + result.txt.getAbsolutePath()));
            }
        } catch (Exception e) {
            sender.sendMessage(new TextComponentString("[exporttic] Export failed: " + e));
            if (ExportTic.logger != null) {
                ExportTic.logger.error("exporttic trait export failed", e);
            }
        }
    }
}
