package exporttic;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.text.TextComponentString;

import java.io.File;

public class CommandExportTicMaterial extends CommandBase {

    @Override
    public String getName() {
        return "exportticmaterial";
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/exportticmaterial [language] - export every Tinkers' Construct material, e.g. /exportticmaterial zh_cn";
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
            TicExporter.ExportResult result = TicExporter.export(runDir, language);
            sender.sendMessage(new TextComponentString("[exporttic] Exported " + result.count
                    + " materials in " + result.language + "."));
            if (result.textures > 0) {
                sender.sendMessage(new TextComponentString("[exporttic] Textures: " + result.textures
                        + " files in " + new File(result.json.getParentFile(), "textures").getAbsolutePath()));
            } else if (server.isSinglePlayer()) {
                sender.sendMessage(new TextComponentString("[exporttic] Textures: none written."));
            } else {
                sender.sendMessage(new TextComponentString("[exporttic] Textures skipped: need the client side."));
            }
            sender.sendMessage(new TextComponentString("[exporttic] JSON: " + result.json.getAbsolutePath()));
        } catch (Exception e) {
            sender.sendMessage(new TextComponentString("[exporttic] Export failed: " + e));
            if (ExportTic.logger != null) {
                ExportTic.logger.error("exporttic material export failed", e);
            }
        }
    }
}
