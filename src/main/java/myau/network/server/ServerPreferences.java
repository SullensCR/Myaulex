package myau.network.server;

import java.util.List;
import java.util.ArrayList;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

public record ServerPreferences(boolean useDefaults, ConnectionOptions options, List<String> anticheats) {
    public static final List<String> ANTICHEATS=List.of("Grim","Watchdog","NCP","Verus","Polar","Vulcan","Intave","Matrix","Karhu","AAC","Sparky","Demon");
    public static final ServerPreferences DEFAULT=new ServerPreferences(true,ConnectionOptions.DEFAULT,List.of());
    public ServerPreferences {
        if (options==null || anticheats==null || anticheats.stream().anyMatch(a->!ANTICHEATS.contains(a)))
            throw new IllegalArgumentException("Invalid server preferences");
        anticheats=anticheats.stream().distinct().toList();
    }
    public static ServerPreferences read(NBTTagCompound nbt) {
        if (nbt.hasNoTags()) return DEFAULT;
        ArrayList<String> names=new ArrayList<>(); NBTTagList list=nbt.getTagList("anticheats",8);
        for(int i=0;i<Math.min(ANTICHEATS.size(),list.tagCount());i++) {
            String name=list.getStringTagAt(i); if(ANTICHEATS.contains(name)) names.add(name);
        }
        return new ServerPreferences(!nbt.hasKey("use-defaults",1)||nbt.getBoolean("use-defaults"),ConnectionOptions.read(nbt),names);
    }
    public void write(NBTTagCompound nbt) {
        nbt.setBoolean("use-defaults",useDefaults); options.write(nbt);
        NBTTagList list=new NBTTagList(); for(String name:anticheats) list.appendTag(new NBTTagString(name));
        nbt.setTag("anticheats",list);
    }
}
