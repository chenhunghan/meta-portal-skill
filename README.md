# meta-portal-skill

**Give your old Facebook/Meta Portal a new life, by asking an AI agent.**

This is a *skill*: a set of instructions and tools that teaches agents such as Claude Code, Codex or
Cursor how Portals work. You say what you want, and the agent does it over a USB cable. No root needed.

## What you can ask for

- "Turn our Portal into a kitchen display with a clock, weather and Apple Music."
- "The kids may only open music. Everything else needs a PIN."
- "I want to pick the Portal in the YouTube app on my iPhone, like a TV."
- "Add a button that video calls Grandma."
- "Let me say *Hey Muse* from the sofa and hear the answer."
- "Stop the camera from watching all day, but keep video calls working."
- "It shows *Factory data reset*. What do I press?"

## Add it to your agent

```bash
npx skills add chenhunghan/meta-portal-skill
```

It asks which agent you use. Prefer to do it by hand? Copy the `meta-portal` folder into your agent's
skills folder, for Claude Code that is `~/.claude/skills/`.

In the Claude app, upload `meta-portal.skill` from the
[latest release](https://github.com/chenhunghan/meta-portal-skill/releases/latest). There it can only advise you,
not control the Portal.

## Connect your Portal

1. On the Portal: **Settings > Debug > ADB Enabled**.
2. Connect it to your computer with a USB-C data cable and tap **Allow**.
3. Tell your agent what you want.

## Good to know

- **Use it at your own risk.** The skill is careful and saves your settings first, but a bad change can
  still end in a factory reset.
- **Tested on** a first-generation Portal+ (Android 9) and a Portal with Android 10. Tried another model?
  Please [open an issue](https://github.com/chenhunghan/meta-portal-skill/issues) and say how it went, without
  names, network names or serial numbers.
- Portals no longer get security updates, so don't use them for banking or work.

[MIT licence](LICENSE). Not affiliated with Meta.
