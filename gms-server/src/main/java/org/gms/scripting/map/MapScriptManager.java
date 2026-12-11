/*
This file is part of the OdinMS Maple Story Server
Copyright (C) 2008 Patrick Huy <patrick.huy@frz.cc>
Matthias Butz <matze@odinms.de>
Jan Christian Meyer <vimes@odinms.de>

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as
published by the Free Software Foundation version 3 as published by
the Free Software Foundation. You may not use, modify or distribute
this program under any other version of the GNU Affero General Public
License.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package org.gms.scripting.map;

import org.gms.client.Character;
import org.gms.client.Client;
import org.gms.soloMapling.BotClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.gms.scripting.AbstractScriptManager;

import javax.script.Invocable;
import javax.script.ScriptException;
import java.util.HashMap;
import java.util.Map;

public class MapScriptManager extends AbstractScriptManager {
    private static final Logger log = LoggerFactory.getLogger(MapScriptManager.class);
    private static final MapScriptManager instance = new MapScriptManager();

    private final Map<String, Invocable> scripts = new HashMap<>();

    public static MapScriptManager getInstance() {
        return instance;
    }

    public void reloadScripts() {
        scripts.clear();
    }

    public boolean runMapScript(Client c, String mapScriptPath, boolean firstUser) {
        if (c == null) {
            return false;
        }
        // 地图脚本是给真人走的（onFirstUserEnter 会建 NPC / 布怪、onUserEnter 会弹对话、传送），
        // 机器人不该触发它们。以前是靠「无头客户端 getPlayer() 恒为 null」天然挡掉，
        // 现在每个机器人都有自己的客户端且 player 非空，必须按客户端类型显式跳过。
        if (c instanceof BotClient) {
            return false;
        }
        Character chr = c.getPlayer();
        if (chr == null) {
            return false;
        }
        if (firstUser) {
            int mapid = chr.getMapId();
            if (chr.hasEntered(mapScriptPath, mapid)) {
                return false;
            } else {
                chr.enteredScript(mapScriptPath, mapid);
            }
        }

        Invocable iv = scripts.get(mapScriptPath);
        if (iv != null) {
            try {
                //map脚本全局共享GraalVM context，按iv实例串行化，避免多线程并发进入
                synchronized (iv) {
                    iv.invokeFunction("start", new MapScriptMethods(c));
                }
                return true;
            } catch (final ScriptException | NoSuchMethodException e) {
                e.printStackTrace();
            }
        }

        try {
            iv = (Invocable) getInvocableScriptEngine("map/" + mapScriptPath + ".js");
            if (iv == null) {
                return false;
            }

            scripts.put(mapScriptPath, iv);
            synchronized (iv) {
                iv.invokeFunction("start", new MapScriptMethods(c));
            }
            return true;
        } catch (final Exception e) {
            log.error("Error running map script {}", mapScriptPath, e);
        }

        return false;
    }
}