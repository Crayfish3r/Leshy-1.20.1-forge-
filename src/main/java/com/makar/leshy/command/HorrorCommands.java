package com.makar.leshy.command;

import com.makar.leshy.Leshy;
import com.makar.leshy.director.HorrorDirector;
import com.makar.leshy.director.DirectorPolicy;
import com.makar.leshy.director.NightmarePolicy;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.function.Function;

public final class HorrorCommands {
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var cues=Commands.literal("cue");
        for(var kind:com.makar.leshy.horror.CueKind.values()) {
            if(kind.creature() || kind==com.makar.leshy.horror.CueKind.CLEAR) continue;
            cues.then(Commands.literal(kind.name().toLowerCase(java.util.Locale.ROOT)).then(Commands.argument("target",EntityArgument.player())
                .executes(c->{var target=EntityArgument.getPlayer(c,"target");return with(c.getSource(),d->d.debugCue(target,kind));})));
        }
        cues.then(Commands.literal("clear").then(Commands.argument("target",EntityArgument.player())
                .executes(c->{var target=EntityArgument.getPlayer(c,"target");return with(c.getSource(),d->d.debugClearCue(target));})));
        var profile=Commands.literal("profile").executes(c->with(c.getSource(),HorrorDirector::intelligenceStatus));
        profile.then(Commands.literal("auto").executes(c->with(c.getSource(),d->d.debugProfile(null))));
        for(var type:com.makar.leshy.ai.UtilityBrain.Archetype.values())
            profile.then(Commands.literal(type.name().toLowerCase(java.util.Locale.ROOT)).executes(c->with(c.getSource(),d->d.debugProfile(type))));
        var ai=Commands.literal("ai").executes(c->with(c.getSource(),HorrorDirector::intelligenceStatus));
        var force=Commands.literal("force");
        for(var intent:com.makar.leshy.ai.UtilityBrain.Intent.values())
            force.then(Commands.literal(intent.name().toLowerCase(java.util.Locale.ROOT)).executes(c->with(c.getSource(),d->d.debugIntent(intent))));
        ai.then(force);
        var combat=Commands.literal("combat").executes(c->with(c.getSource(),HorrorDirector::combatStatus));
        var attack=Commands.literal("attack");
        for(var type:com.makar.leshy.ai.CombatPolicy.Attack.values())
            attack.then(Commands.literal(type.name().toLowerCase(java.util.Locale.ROOT)).executes(c->with(c.getSource(),d->d.debugAttack(type))));
        combat.then(attack);
        combat.then(Commands.literal("burst").executes(c->with(c.getSource(),d->d.debugMovement(false))));
        combat.then(Commands.literal("jump").executes(c->with(c.getSource(),d->d.debugMovement(true))));
        var traversal=Commands.literal("traversal").executes(c->with(c.getSource(),HorrorDirector::traversalStatus));
        for(String action:new String[]{"mantle","wall","jump","drop","door","swim","crawl"})
            traversal.then(Commands.literal(action).executes(c->with(c.getSource(),d->d.debugTraversal(action))));
        var navigation=Commands.literal("nav").executes(c->with(c.getSource(),HorrorDirector::navigationStatus))
                .then(Commands.literal("replan").executes(c->with(c.getSource(),HorrorDirector::debugNavigationReplan)))
                .then(Commands.literal("particles").executes(c->with(c.getSource(),d->c.getSource().getEntity() instanceof ServerPlayer player
                        ?d.debugNavigationParticles(player):"Rejected: particles require a player")));
        var nightmare=Commands.literal("nightmare").executes(c->with(c.getSource(),HorrorDirector::nightmareStatus));
        nightmare.then(Commands.literal("next").executes(c->with(c.getSource(),HorrorDirector::debugStoryNext)));
        nightmare.then(Commands.literal("stop").executes(c->with(c.getSource(),HorrorDirector::debugStoryStop)));
        var run=Commands.literal("run");
        for(var story:NightmarePolicy.Story.values()) {
            var name=Commands.literal(story.name().toLowerCase(java.util.Locale.ROOT));
            for(boolean group:new boolean[]{false,true}) {
                var mode=Commands.literal(group?"group":"solo");
                for(var climax:DirectorPolicy.Kind.values()) {
                    if(climax!=DirectorPolicy.Kind.ATMOSPHERE && !NightmarePolicy.physical(story))continue;
                    mode.then(Commands.literal(climax.name().toLowerCase(java.util.Locale.ROOT))
                        .then(Commands.argument("target",EntityArgument.player()).executes(c->{
                            var target=EntityArgument.getPlayer(c,"target");
                            return with(c.getSource(),d->d.debugStory(target,story,group,climax));
                        })));
                }
                name.then(mode);
            }
            run.then(name);
        }
        nightmare.then(run);
        dispatcher.register(Commands.literal("leshy").requires(s -> s.hasPermission(2))
                .executes(c -> with(c.getSource(), HorrorDirector::status))
                .then(cues)
                .then(profile)
                .then(ai)
                .then(combat)
                .then(traversal)
                .then(navigation)
                .then(nightmare)
                .then(Commands.literal("paranormal").executes(c->with(c.getSource(),HorrorDirector::paranormalStatus)))
                .then(Commands.literal("predator").executes(c->with(c.getSource(),HorrorDirector::predatorStatus))
                    .then(Commands.literal("memory").executes(c->with(c.getSource(),HorrorDirector::predatorStatus)))
                    .then(Commands.literal("retarget").then(Commands.argument("target",EntityArgument.player())
                        .executes(c->{var target=EntityArgument.getPlayer(c,"target");return with(c.getSource(),d->d.debugRetarget(target));}))))
                .then(Commands.literal("auto")
                        .then(Commands.literal("off").executes(c->with(c.getSource(),d->d.debugAutomatic(false))))
                        .then(Commands.literal("on").executes(c->with(c.getSource(),d->d.debugAutomatic(true)))))
                .then(Commands.literal("resistance").executes(c -> with(c.getSource(), HorrorDirector::resistanceStatus))
                        .then(Commands.literal("reload").executes(c -> with(c.getSource(), HorrorDirector::reloadLights)))
                        .then(Commands.literal("light").then(Commands.argument("target", EntityArgument.player()).executes(c -> {
                            var target=EntityArgument.getPlayer(c,"target");
                            return with(c.getSource(), d->d.inspectLight(target));
                        }))))
                .then(Commands.literal("status").executes(c -> with(c.getSource(), HorrorDirector::status)))
                .then(Commands.literal("player").then(Commands.argument("target", EntityArgument.player())
                        .executes(c -> {
                            var target = EntityArgument.getPlayer(c, "target");
                            return with(c.getSource(), d -> d.describe(target));
                        })))
                .then(Commands.literal("recent").executes(c -> with(c.getSource(), d -> {
                    var history = d.recent();
                    return history.isEmpty() ? "No plans yet" : String.join("\n", history);
                })))
                .then(Commands.literal("stalker").executes(c -> with(c.getSource(), HorrorDirector::encounterStatus)))
                .then(Commands.literal("dismiss").executes(c -> with(c.getSource(), HorrorDirector::dismissEncounter)))
                .then(Commands.literal("stalk").then(Commands.argument("target", EntityArgument.player()).executes(c -> {
                    var target = EntityArgument.getPlayer(c, "target");
                    return with(c.getSource(), d -> d.debugEncounter(target, DirectorPolicy.Kind.STALK));
                })))
                .then(Commands.literal("hunt").then(Commands.argument("target", EntityArgument.player()).executes(c -> {
                    var target = EntityArgument.getPlayer(c, "target");
                    return with(c.getSource(), d -> d.debugEncounter(target, DirectorPolicy.Kind.HUNT));
                })))
                .then(Commands.literal("pause").executes(c -> with(c.getSource(), d -> { d.setPaused(true); return "LESHY paused (night state cleared)"; })))
                .then(Commands.literal("resume").executes(c -> with(c.getSource(), d -> { d.setPaused(false); return "LESHY resumed (subject to config and world clock)"; }))));
    }
    private static int with(CommandSourceStack source, Function<HorrorDirector, String> action) {
        var d = Leshy.director(source.getServer());
        if (d == null) { source.sendFailure(Component.literal("LESHY runtime not started")); return 0; }
        String result = action.apply(d);
        if (result.startsWith("Rejected:")) { source.sendFailure(Component.literal(result)); return 0; }
        source.sendSuccess(() -> Component.literal(result), false);
        return 1;
    }
    private HorrorCommands() {}
}
