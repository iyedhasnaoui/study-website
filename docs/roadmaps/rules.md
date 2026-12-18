# Roadmap rules

- **Preview** is read-only and open to everyone who can see the roadmap. Selecting a step centres it and opens its notes beside the board (below it on narrow screens).
- **Edit** is for the author, unless the roadmap is rejected. The editor warns before you leave through its links, the Zitouna tabs, **Back to Home** or the logo with unsaved changes. The browser's Back button does not warn.

## Graph rules

Checked by `RoadmapGraphValidator` before a graph is saved:

- between 3 and 25 steps (from 20 on, the app suggests splitting the roadmap);
- every step is reachable from the main topic;
- no loops;
- a step leads to several next steps only if it is marked as a gate.

See also the [preview and UI notes](README.md).
