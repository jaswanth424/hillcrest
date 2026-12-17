// Artwork for Home: the same four players and two waiting people as the sign-in banner (img/court-*.svg).
const player = (skin, shirt, paddle, hair, reach, rot, flip) => `<svg viewBox="-18 -66 40 69" aria-hidden="true"><g transform="${flip ? "scale(-1,1) translate(-4,0)" : ""}">
  <ellipse cx="0" cy="1" rx="11" ry="2.6" fill="#00000035"/><path d="M-3,-22 L-9,-1 M3,-22 L8,-3" stroke="${skin}" stroke-width="3.6" stroke-linecap="round"/><path d="M-11,-1 h6 M6,-3 h6" stroke="#F8FAFC" stroke-width="3" stroke-linecap="round"/>
  <rect x="-6" y="-27" width="12" height="9" rx="2.5" fill="#1E293B"/><rect x="-6.5" y="-42" width="13" height="17" rx="5" fill="${shirt}"/><path d="M-5,-38 L-11,-28 M5,-38 L13,${reach}" stroke="${skin}" stroke-width="3" stroke-linecap="round"/>
  <g transform="translate(13,${reach}) rotate(${rot})"><rect x="-1.3" y="-1" width="2.6" height="6" fill="#1F2937"/><rect x="-5" y="-14" width="10" height="14" rx="4.5" fill="${paddle}"/></g>
  <circle cx="0" cy="-48" r="6" fill="${skin}"/><path d="M-6,-49 a6,6 0 0 1 12,0 z" fill="${hair}"/></g></svg>`;

const sitter = (x, skin, shirt, paddle, hair) => `<g transform="translate(${x},62)"><path d="M-3,-22 L-4,-1 M3,-22 L4,-1" stroke="${skin}" stroke-width="3.6" stroke-linecap="round"/><path d="M-6,-1 h5 M2,-1 h5" stroke="#F8FAFC" stroke-width="3" stroke-linecap="round"/>
  <rect x="-6" y="-27" width="12" height="9" rx="2.5" fill="#1E293B"/><rect x="-6.5" y="-42" width="13" height="17" rx="5" fill="${shirt}"/><path d="M-5,-38 L-8,-24 M5,-38 L8,-24" stroke="${skin}" stroke-width="3" stroke-linecap="round"/>
  <g transform="translate(9,-22) rotate(10)"><rect x="-1.3" y="0" width="2.6" height="6" fill="#1F2937"/><rect x="-5" y="5" width="10" height="13" rx="4.5" fill="${paddle}"/></g><circle cx="0" cy="-48" r="6" fill="${skin}"/><path d="M-6,-49 a6,6 0 0 1 12,0 z" fill="${hair}"/></g>`;

/** Two players on each side of the net. */
export const LOTTERY_PLAYERS = player("#F1C27D", "#F97316", "#FACC15", "#3F2A14", -48, -39) + player("#8D5524", "#EC4899", "#22D3EE", "#111827", -38, -29);
export const SPLIT_PLAYERS = player("#E0AC69", "#0EA5E9", "#F472B6", "#1F2937", -52, -43, true) + player("#C68642", "#FACC15", "#A78BFA", "#4B2E16", -44, -35, true);
/** The two people waiting next to "Next up". */
export const BENCH = `<svg class="bench" viewBox="0 0 110 64" aria-hidden="true"><path d="M14,40 v24 M96,40 v24" stroke="#6B2F0A" stroke-width="4"/><rect x="6" y="36" width="98" height="7" rx="2" fill="#9A3F10"/>${sitter(36, "#FFDBAC", "#A3E635", "#F97316", "#7C4A1E")}${sitter(74, "#A0662F", "#F43F5E", "#38BDF8", "#111827")}</svg>`;
