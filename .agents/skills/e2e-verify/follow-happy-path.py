#!/usr/bin/env python3
import os
import re
import sys
import time

base = sys.argv[1]
paths = {
    "Alice": os.path.join(base, "bots", "Alice.log"),
    "Bob": os.path.join(base, "bots", "Bob.log"),
}
handles = {}
offsets = {name: 0 for name in paths}
joins = {name: 0 for name in paths}
last_health = {}


def event(text):
    print(text, flush=True)


def strip_timestamp(line):
    return re.sub(r"^\S+\s+", "", line.rstrip())


def translate(name, line):
    msg = strip_timestamp(line)

    if "Connecting as" in msg:
        return f"[{name}] connecting over the Minecraft protocol"
    if "Connected to" in msg:
        return f"[{name}] connected to server ({msg.split('Connected to ')[-1]})"
    if "Entered game" in msg:
        return f"[{name}] entered game: {msg.split('Entered game: ')[-1]}"
    if "Facing:" in msg:
        return f"[{name}] facing the join sign"
    if "Chat: command.unknown.argument" in msg:
        return f"[{name}] non-op arena creation rejected: command.unknown.argument"
    if "Use block:" in msg:
        return f"[{name}] useBlock packet sent: {msg.split('Use block: ', 1)[-1]}"
    if "Chat: [ketto] Joined arena:" in msg:
        joins[name] += 1
        phase = "initial join" if joins[name] == 1 else "rejoin"
        return f"[{name}] sign click accepted ({phase}): Joined arena: e2e"
    if "Waiting for one more player" in msg:
        return f"[{name}] waiting for opponent"
    if "Teleporting in:" in msg:
        return f"[{name}] countdown: {msg.split('Teleporting in: ')[-1]}"
    if "Game start!" in msg:
        return f"[{name}] game start"
    if "Teleport" in msg and "Position(" in msg:
        pos = msg.split("Position(", 1)[1].split(")", 1)[0]
        return f"[{name}] teleport: {pos}"
    if "Attack: Bob" in msg:
        return "[Alice] attack packet sent to Bob"
    if name == "Bob" and "Health:" in msg:
        try:
            value = float(msg.split("Health: ", 1)[1])
        except ValueError:
            return None
        previous = last_health.get(name)
        last_health[name] = value
        if previous is None:
            return None
        if value <= previous - 0.5 or (value == 20.0 and previous < 20.0):
            return f"[Bob] health changed: {value:g}"
        return None
    if "Alice won the match" in msg:
        return f"[{name}] match result: Alice won the match in arena e2e!"
    if name == "Bob" and "Chat: death.attack.player" in msg:
        return "[Bob] death message: death.attack.player"
    if "Respawned" in msg:
        return f"[{name}] automatic respawn"
    if "Command: /ketto stats" in msg:
        return f"[{name}] sent /ketto stats"
    if "Chat: [ketto] Win:" in msg or "Chat: [ketto] Lose:" in msg or "Chat: [ketto] W/L" in msg:
        return f"[{name}] stats response: {msg.split('Chat: [ketto] ', 1)[-1]}"
    if "Command: /ketto leave" in msg:
        return f"[{name}] sent /ketto leave"
    if "You left the arena" in msg and msg.startswith("Chat:"):
        return f"[{name}] leave response: You left the arena"
    if "Disconnected: Bot disconnected" in msg:
        return f"[{name}] disconnected at test teardown"
    return None


event("--- Alice/Bob bot protocol events ---")
while True:
    emitted = False
    for name, path in paths.items():
        if name not in handles:
            if not os.path.exists(path):
                continue
            handles[name] = open(path, "r", encoding="utf-8", errors="replace")
        handle = handles[name]
        handle.seek(offsets[name])
        for line in handle.readlines():
            text = translate(name, line)
            if text:
                event(text)
                emitted = True
        offsets[name] = handle.tell()
    time.sleep(0.05 if emitted else 0.15)
