package ru.gates;
import java.util.*;
import net.minecraft.commands.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.core.HolderLookup;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import static net.minecraft.commands.Commands.*;
import static com.mojang.brigadier.arguments.StringArgumentType.*;

@Mod("dimgates")
public final class Gates {
 public Gates(){
  NeoForge.EVENT_BUS.addListener(this::travel);
  NeoForge.EVENT_BUS.addListener(this::tick);
  NeoForge.EVENT_BUS.addListener(this::register);
 }
 static class Rule {
  boolean open;
  final Map<String,Boolean> overrides=new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
  boolean allows(String name){return overrides.getOrDefault(name,open);}
  String status(){
   StringJoiner j=new StringJoiner(", ");
   overrides.forEach((n,v)->j.add((v?"+":"-")+n));
   return (open?"открыто":"закрыто")+" | Исключения: "+(j.length()==0?"нет":j);
  }
 }
 static class State extends SavedData {
  final Map<String,Rule> rules=Map.of("nether",new Rule(),"end",new Rule());
  static State read(CompoundTag t,HolderLookup.Provider provider){
   State s=new State();
   s.rules.forEach((key,r)->{
    r.open=t.getBoolean(key);
    var list=t.getCompound(key+"Players");
    for(String name:list.getAllKeys())r.overrides.put(name,list.getBoolean(name));
   });
   return s;
  }
  public CompoundTag save(CompoundTag t,HolderLookup.Provider provider){
   rules.forEach((key,r)->{
    t.putBoolean(key,r.open);
    var list=new CompoundTag();
    r.overrides.forEach(list::putBoolean);
    t.put(key+"Players",list);
   });
   return t;
  }
  static final Factory<State> FACTORY=new Factory<>(State::new,State::read);
 }
 static State state(MinecraftServer server){
  return server.overworld().getDataStorage().computeIfAbsent(State.FACTORY,"dimgates");
 }
 static boolean blocked(ServerPlayer p,net.minecraft.resources.ResourceKey<Level> dim){
  String key=dim.equals(Level.NETHER)?"nether":dim.equals(Level.END)?"end":null;
  return key!=null&&!state(p.getServer()).rules.get(key).allows(p.getGameProfile().getName());
 }
 void travel(EntityTravelToDimensionEvent e){
  if(e.getEntity() instanceof ServerPlayer p&&blocked(p,e.getDimension())){
   e.setCanceled(true);
   p.displayClientMessage(Component.literal("§cДоступ в это измерение закрыт"),true);
  }
 }
 void tick(ServerTickEvent.Post e){
  var world=e.getServer().overworld();
  for(ServerPlayer p:List.copyOf(e.getServer().getPlayerList().getPlayers())){
   if(!p.isAlive()||p.isRemoved()||!blocked(p,p.level().dimension()))continue;
   var pos=p.adjustSpawnLocation(world,world.getSharedSpawnPos()).getBottomCenter();
   p.teleportTo(world,pos.x,pos.y,pos.z,0,0);
   p.fallDistance=0;
   p.sendSystemMessage(Component.literal("Доступ закрыт. Возврат на спавн обычного мира."));
  }
 }
 int run(CommandSourceStack src,String key,String action,String name){
  State s=state(src.getServer());
  Rule r=s.rules.get(key);
  if(name!=null&&!name.matches("[A-Za-z0-9_]{1,16}")){
   src.sendFailure(Component.literal("Укажите игровой ник до 16 символов"));return 0;
  }
  switch(action){
   case "open","close" -> r.open=action.equals("open");
   case "allow","deny" -> r.overrides.put(name,action.equals("allow"));
   case "reset" -> r.overrides.remove(name);
  }
  boolean edit=!action.equals("status");
  if(edit)s.setDirty();
  src.sendSuccess(()->Component.literal(key+" — "+r.status()),edit);
  return 1;
 }
 void register(RegisterCommandsEvent e){
  var root=literal("dimgate").requires(src->src.hasPermission(3));
  for(String key:List.of("nether","end")){
   var branch=literal(key).executes(c->run(c.getSource(),key,"status",null));
   for(String a:List.of("open","close","status"))
    branch.then(literal(a).executes(c->run(c.getSource(),key,a,null)));
   for(String a:List.of("allow","deny","reset"))
    branch.then(literal(a).then(argument("player",word()).suggests((c,b)->SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(),b))
     .executes(c->run(c.getSource(),key,a,getString(c,"player")))));
   root.then(branch);
  }
  e.getDispatcher().register(root);
 }
}
