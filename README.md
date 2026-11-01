# Obsidian Better Together

**Chat, research, agents, and shared work around your knowledge in Obsidian.**

Better Together is an independent community project. Its direction is to help people move from a question to sourced research and completed work, with models and agents collaborating around the user's knowledge while the user stays in control.

This is an honest first slice. Version 0.1.0 provides an Obsidian chat view and reusable profiles for OpenAI-compatible endpoints. You can include the active note only by checking an explicit context option. Web research, agent tools, project workspaces, and multi-provider task orchestration are future work.

## North Star

- **Chat:** one place to ask, refine, and continue work.
- **Research:** gather claims from sources and keep citations attached to results.
- **Agents:** delegate bounded work to tools and providers with approval before changes.
- **Work and Cowork:** carry tasks, context, artifacts, and handoffs across conversations.
- **Multi-provider orchestration:** choose a provider for each step and let providers collaborate through explicit, inspectable handoffs.

## What works in 0.1.0

- Open a native chat view from the ribbon or command palette.
- Configure multiple OpenAI-compatible provider profiles and choose one per chat.
- Store API credentials through Obsidian SecretStorage. Plugin settings save only the secret reference.
- Send the text you type to the selected provider.
- Include the active Markdown note only when you enable **Include active note**.
- Keep the current conversation in memory for the open view; it is not written to the vault or plugin data.

## Install and develop

The GitHub repository is the source of truth. Releases use tags matching the versions in manifest.json and package.json. GitHub Actions builds a draft release containing main.js, manifest.json, and styles.css for review. No Android APKs are included.

Use a separate development vault, install Node.js 22 or newer, then run npm ci, npm run lint, and npm run build. Link the project directory into .obsidian/plugins/better-together in the development vault. Enable the plugin and reload after changes.

To prepare a release, update the same x.y.z version in manifest.json and package.json, commit the change, then push a tag with that version. GitHub Actions checks, builds, and creates a draft release for review.

## Data and network

- No request is made until you press Send.
- Only the selected provider receives your message. Active-note text is sent only when you enable the explicit option.
- The provider's privacy and retention terms apply to submitted content.
- API keys are selected through Obsidian SecretStorage; their values are not placed in data.json.
- Provider URLs require HTTPS, except loopback endpoints such as localhost for local models.
- No telemetry, background indexing, automatic note edits, or self-updating code is included.
- Chat history is temporary and disappears when the chat view closes.

See docs/ARCHITECTURE.md, docs/ROADMAP.md, and SECURITY.md.

## Community listing status

This repository is prepared for GitHub releases and has not been submitted to the Obsidian Community directory. A project license and directory review are still needed before submission. The plugin is independent and is not affiliated with or endorsed by Obsidian.

The GitHub repository is obsidian-better-together. The plugin's stable ID is better-together; keep it unchanged after publication so Obsidian can recognize upgrades.
