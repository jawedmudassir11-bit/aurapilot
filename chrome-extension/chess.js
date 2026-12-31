// LumenDesk 7.2 — Chess.com-Style FIDE Arena (E.I.01) + Iterative Deepening Engine + SVG Staunton Pieces
// Self-contained: injects its own Chess.com-inspired dark charcoal shell, 4 board themes, crisp SVG pieces,
// drag-and-drop + click-to-move, right-click arrows/highlights, inline promotion picker, eval bar with M# readout,
// captured pieces + material diff, WebAudio sounds, opening classifier, move quality badges, PGN/FEN export,
// history scrubber, and stronger TT + Killer + Quiescence Alpha-Beta AI.
// Strictly fair-play local Play-vs-AI & coaching arena (never cheats on external multiplayer sites).

(function (global) {
  "use strict";

  const FIDE_LAWS_KNOWLEDGE = `
OFFICIAL FIDE LAWS OF CHESS (E.I.01 — Dresden 2008 / Effective 1 July 2009):
- Article 1 (Nature & Objectives): Alternating moves, White starts (1.1). Objective is checkmate; capturing or leaving king in check is illegal (1.2). Drawn if neither side can checkmate (1.3).
- Article 2 (Board & Setup): 8x8 alternating squares; near-right corner is light (h1/a8, 2.1). 16 pieces per side (2.2). Files a-h, ranks 1-8, diagonals (2.4).
- Article 3 (Moves): No moving onto own piece; pinned piece still attacks squares (3.1). Bishop diagonal (3.2), Rook rank/file (3.3), Queen combined (3.4), no jumping (3.5). Knight L-jump (3.6). Pawn forward 1 (3.7a), 2 on first move if clear (3.7b), diagonal capture (3.7c), en passant ONLY on immediate next move (3.7d), promotion to Q/R/B/N immediate on far rank (3.7e). King 1 adjacent safe square or castling (3.8a): lost if king/rook moved (3.8b.1), blocked temporarily if king in check, crosses or lands on attacked square, or pieces between (3.8b.2). Check & legality (3.9).
- Article 4 (Act of Moving): One hand (4.1), j'adoube / I adjust (4.2), touch-move (4.3), castling touch order king-first (4.4).
- Article 5 (Completion): Checkmate (5.1a), resign (5.1b). Stalemate (5.2a), dead position (5.2b), draw agreement (5.2c), threefold repetition (5.2d), 50-move rule (5.2e).
- Article 6 (Chess Clock): Flag fall loses unless opponent cannot checkmate (6.9). Same hand stops clock (6.7b).
- Article 9 (Draws): Draw offer after move & before hitting clock (9.1b). Threefold repetition includes side to move + castling + en passant (9.2). 50 consecutive moves each without pawn move or capture (9.3). Dead position (9.6).
- Appendices A & B: Rapidplay = 15 to <60 min; Blitz = <15 min (time + 60*increment).
- Appendix C (Algebraic Notation): K, Q, R, B, N; pawns omitted; x=capture; e.p.=en passant; 0-0 / 0-0-0=castling; +=check; #=mate; (=)=draw offer; disambiguate file then rank (Ngf3, N5f3).
- Appendix F (Chess960): King between rooks, bishops on opposite-colored squares, Black mirrors White; castling finishes on standard c1/d1 or g1/f1 (c8/d8 or g8/f8).`;

  const FILES = "abcdefgh";
  const MAT = { p: 100, n: 320, b: 330, r: 500, q: 900, k: 20000 };
  const CAP_VAL = { q: 9, r: 5, b: 3, n: 3, p: 1 };
  const BOTS = {
    1: { name: "Martin", rating: 800, title: "Casual", avatar: "M", color: "#5f9d3f" },
    2: { name: "Isabel", rating: 1200, title: "Club", avatar: "I", color: "#4f8cc9" },
    3: { name: "Nelson", rating: 1600, title: "Strong", avatar: "N", color: "#d67a2a" },
    4: { name: "Coach Carbon", rating: 2050, title: "Master", avatar: "C", color: "#9c4dcc" },
  };
  const THEMES = {
    green: { label: "Green (Classic)", light: "#ebecd0", dark: "#739552", lastL: "#f5f682", lastD: "#b9ca43", sel: "#f6f669" },
    wood:  { label: "Tournament Wood", light: "#f0d9b5", dark: "#b58863", lastL: "#cdd16a", lastD: "#aaa23a", sel: "#f6e57b" },
    icy:   { label: "Icy Sea", light: "#dee3e6", dark: "#8ca2ad", lastL: "#b8e0f5", lastD: "#67b2d8", sel: "#7cd8ff" },
    glass: { label: "Lumen Glass", light: "#dce8f5", dark: "#4b7eb8", lastL: "#9edbf7", lastD: "#2c86c4", sel: "#38d9f8" },
  };

  // Crisp classic Staunton SVG paths (45x45 viewBox, identical across macOS/Windows/Retina!)
  function pieceSvg(code) {
    if (!code) return "";
    const w = code[0] === "w";
    const t = code[1];
    const fill = w ? "#ffffff" : "#262421";
    const stroke = w ? "#1a1816" : "#11100e";
    const det = w ? "#1a1816" : "#f1f0ec";
    const sw = "1.6";
    let body = "";
    if (t === "p") {
      body = `<path d="M22.5 9c-2.21 0-4 1.79-4 4 0 .89.29 1.71.78 2.38C17.33 16.5 16 18.59 16 21c0 2.03.94 3.84 2.41 5.03-3 1.06-7.41 5.55-7.41 13.47h23c0-7.92-4.41-12.41-7.41-13.47 1.47-1.19 2.41-3 2.41-5.03 0-2.41-1.33-4.5-3.28-5.62.49-.67.78-1.49.78-2.38 0-2.21-1.79-4-4-4z" fill="${fill}" stroke="${stroke}" stroke-width="${sw}" stroke-linecap="round"/>`;
    } else if (t === "r") {
      body = `<g fill="${fill}" stroke="${stroke}" stroke-width="${sw}" stroke-linejoin="round">
        <path d="M9 39h27v-3H9v3zM12 36v-4h21v4H12zM11 14V9h4v2h5V9h5v2h5V9h4v5"/>
        <path d="M34 14l-3 3H14l-3-3"/><path d="M31 17v12.5H14V17"/><path d="M31 29.5l1.5 2.5h-20l1.5-2.5"/>
        <path d="M11 14h23" fill="none" stroke="${det}" stroke-width="1.2"/>
        <path d="M14 17h17M14 29.5h17" fill="none" stroke="${w ? stroke : '#8e8a82'}" stroke-width="1.1"/></g>`;
    } else if (t === "n") {
      body = `<g fill="${fill}" stroke="${stroke}" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round">
        <path d="M22 10c10.5 1 16.5 8 16 29H15c0-9 10-6.5 8-21"/>
        <path d="M24 18c.38 2.91-5.55 7.37-8 9-3 2-2.82 4.34-5 4-1.04-.94 1.41-3.04 0-3-1 0 .19 1.23-1 2-1 0-4 1-4-4 0-2 6-12 6-12s1.89-1.9 2-3.5c-.73-.99-.5-2-.5-3 1-1 3 2.5 3 2.5h2s.78-1.99 2.5-3c1 0 1 3 1 3"/>
        <circle cx="15" cy="25.5" r="0.9" fill="${det}" stroke="none"/>
        <path d="M9.5 25.5A.5.5 0 1 1 8.5 25.5a.5.5 0 1 1 1 0z" fill="${det}" stroke="none"/>
        <path d="M24.55 10.4l-.45 1.45.5.15c3.15 1 5.65 2.49 7.9 6.75S35.75 29.06 35.25 39l-.05.5h2.25l.05-.5c.5-10.06-.88-16.85-3.25-21.34s-5.79-6.64-9.19-7.16l-.51-.1z" fill="${w ? '#e9e6df' : '#6c6861'}" stroke="none"/></g>`;
    } else if (t === "b") {
      body = `<g fill="${fill}" stroke="${stroke}" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round">
        <path d="M9 36c3.39-.97 10.11.43 13.5-2 3.39 2.43 10.11 1.03 13.5 2 0 0 1.65.54 3 2-.68.97-1.65.99-3 .5-3.39-.97-10.11.46-13.5-1-3.39 1.46-10.11.03-13.5 1-1.35.49-2.32.47-3-.5 1.35-1.94 3-2 3-2z"/>
        <path d="M15 32c2.5 2.5 12.5 2.5 15 0 .5-1.5 0-2 0-2 0-2.5-2.5-4-2.5-4 5.5-1.5 6-11.5-5-15.5-11 4-10.5 14-5 15.5 0 0-2.5 1.5-2.5 4 0 0-.5.5 0 2z"/>
        <circle cx="22.5" cy="8" r="2.5"/>
        <path d="M17.5 26h10M15 30h15m-7.5-14.5v5M20 18h5" fill="none" stroke="${det}" stroke-width="1.35"/></g>`;
    } else if (t === "q") {
      body = `<g fill="${fill}" stroke="${stroke}" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round">
        <circle cx="6" cy="12" r="2"/><circle cx="14" cy="9" r="2"/><circle cx="22.5" cy="8" r="2"/><circle cx="31" cy="9" r="2"/><circle cx="39" cy="12" r="2"/>
        <path d="M9 26c8.5-1.5 21-1.5 27 0l2.5-12.5L31 25l-.3-14.1-5.2 13.6-3-14.5-3 14.5-5.2-13.6L14 25 6.5 13.5 9 26z"/>
        <path d="M9 26c0 2 1.5 2 2.5 4 1 1.5 1 1 .5 3.5-1.5 1-1.5 2.5-1.5 2.5-1.5 1.5.5 2.5.5 2.5 6.5 1 16.5 1 23 0 0 0 1.5-1 0-2.5 0 0 .5-1.5-1-2.5-.5-2.5-.5-2 .5-3.5 1-2 2.5-2 2.5-4-8.5-1.5-18.5-1.5-27 0z"/>
        <path d="M11.5 30c3.5-1 18.5-1 22 0M12 33.5c6-1 15-1 21 0" fill="none" stroke="${w ? stroke : '#d7d4cd'}" stroke-width="1.2"/></g>`;
    } else if (t === "k") {
      body = `<g fill="${fill}" stroke="${stroke}" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round">
        <path d="M22.5 11.63V6M20 8h5" fill="none" stroke="${stroke}" stroke-width="2"/>
        <path d="M22.5 25s4.5-7.5 3-10.5c0 0-1-2.5-3-2.5s-3 2.5-3 2.5c-1.5 3 3 10.5 3 10.5"/>
        <path d="M12.5 37c5.5 3.5 14.5 3.5 20 0v-7s9-4.5 6-10.5c-4-6.5-13.5-3.5-16 4V27v-3.5c-2.5-7.5-12-10.5-16-4-3 6 6 10.5 6 10.5v7"/>
        <path d="M12.5 30c5.5-3 14.5-3 20 0m-20 3.5c5.5-3 14.5-3 20 0m-20 3.5c5.5-3 14.5-3 20 0" fill="none" stroke="${w ? stroke : '#d7d4cd'}" stroke-width="1.2"/></g>`;
    }
    return `<svg class="ldc-piece-svg" viewBox="0 0 45 45" aria-hidden="true">${body}</svg>`;
  }

  // Piece-square tables (White perspective, rank 8 at index 0 -> rank 1 at index 7)
  const PST_P = [0,0,0,0,0,0,0,0, 50,50,50,50,50,50,50,50, 10,10,20,30,30,20,10,10, 5,5,10,28,28,10,5,5, 0,0,0,26,26,0,0,0, 5,-5,-10,0,0,-10,-5,5, 5,10,10,-20,-20,10,10,5, 0,0,0,0,0,0,0,0];
  const PST_N = [-50,-40,-30,-30,-30,-30,-40,-50, -40,-20,0,0,0,0,-20,-40, -30,0,12,16,16,12,0,-30, -30,5,16,24,24,16,5,-30, -30,0,16,24,24,16,0,-30, -30,5,12,16,16,12,5,-30, -40,-20,0,5,5,0,-20,-40, -50,-40,-30,-30,-30,-30,-40,-50];
  const PST_B = [-20,-10,-10,-10,-10,-10,-10,-20, -10,0,0,0,0,0,0,-10, -10,0,6,10,10,6,0,-10, -10,6,8,12,12,8,6,-10, -10,0,12,12,12,12,0,-10, -10,10,10,10,10,10,10,-10, -10,6,0,0,0,0,6,-10, -20,-10,-10,-10,-10,-10,-10,-20];
  const PST_R = [0,0,0,0,0,0,0,0, 6,14,14,14,14,14,14,6, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, -5,0,0,0,0,0,0,-5, 0,0,0,8,8,0,0,0];
  const PST_Q = [-20,-10,-10,-5,-5,-10,-10,-20, -10,0,0,0,0,0,0,-10, -10,0,5,5,5,5,0,-10, -5,0,5,5,5,5,0,-5, 0,0,5,5,5,5,0,-5, -10,5,5,5,5,5,0,-10, -10,0,5,0,0,0,0,-10, -20,-10,-10,-5,-5,-10,-10,-20];
  const PST_K_MG = [-30,-40,-40,-50,-50,-40,-40,-30, -30,-40,-40,-50,-50,-40,-40,-30, -30,-40,-40,-50,-50,-40,-40,-30, -30,-40,-40,-50,-50,-40,-40,-30, -20,-30,-30,-40,-40,-30,-30,-20, -10,-20,-20,-20,-20,-20,-20,-10, 20,20,0,0,0,0,20,20, 20,34,12,0,0,12,34,20];
  const PST_K_EG = [-50,-40,-30,-20,-20,-30,-40,-50, -30,-20,-10,0,0,-10,-20,-30, -30,-10,22,32,32,22,-10,-30, -30,-10,32,42,42,32,-10,-30, -30,-10,32,42,42,32,-10,-30, -30,-10,22,32,32,22,-10,-30, -30,-30,0,0,0,0,-30,-30, -50,-30,-30,-30,-30,-30,-30,-50];

  const OPENING_BOOK = {
    "": ["e2e4", "d2d4", "c2c4", "g1f3"],
    "e2e4": ["c7c5", "e7e5", "e7e6", "c7c6", "d7d5"],
    "d2d4": ["d7d5", "g8f6", "e7e6", "f7f5"],
    "c2c4": ["e7e5", "g8f6", "c7c5"],
    "g1f3": ["d7d5", "g8f6", "c7c5"],
    "e2e4 e7e5": ["g1f3", "b1c3", "f2f4"],
    "e2e4 e7e5 g1f3": ["b8c6", "g8f6"],
    "e2e4 e7e5 g1f3 b8c6": ["f1b5", "f1c4", "d2d4", "b1c3"],
    "e2e4 e7e5 g1f3 b8c6 f1c4": ["f8c5", "g8f6"],
    "e2e4 e7e5 g1f3 b8c6 f1c4 g8f6": ["d2d3", "f3g5", "d2d4"],
    "e2e4 e7e5 g1f3 b8c6 f1b5": ["a7a6", "g8f6"],
    "e2e4 e7e5 g1f3 b8c6 f1b5 a7a6": ["b5a4"],
    "e2e4 e7e5 g1f3 b8c6 f1b5 a7a6 b5a4": ["g8f6"],
    "e2e4 e7e5 g1f3 g8f6": ["f3e5", "d2d4"],
    "e2e4 c7c5": ["g1f3", "b1c3"],
    "e2e4 c7c5 g1f3": ["d7d6", "b8c6", "e7e6"],
    "e2e4 c7c5 g1f3 d7d6": ["d2d4"],
    "e2e4 c7c5 g1f3 d7d6 d2d4": ["c5d4"],
    "e2e4 c7c5 g1f3 d7d6 d2d4 c5d4": ["f3d4"],
    "e2e4 e7e6": ["d2d4"],
    "e2e4 e7e6 d2d4": ["d7d5"],
    "e2e4 c7c6": ["d2d4"],
    "e2e4 c7c6 d2d4": ["d7d5"],
    "d2d4 d7d5": ["c2c4", "g1f3", "c1f4"],
    "d2d4 d7d5 c2c4": ["e7e6", "c7c6", "d5c4"],
    "d2d4 d7d5 c1f4": ["g8f6", "c7c5"],
    "d2d4 g8f6": ["c2c4", "g1f3", "c1f4"],
    "d2d4 g8f6 c2c4": ["e7e6", "g7g6", "e7e5"],
    "d2d4 g8f6 c2c4 g7g6": ["b1c3"],
    "d2d4 g8f6 c2c4 g7g6 b1c3": ["f8g7", "d7d5"],
  };

  const OPENING_NAMES = [
    ["e2e4 e7e5 g1f3 b8c6 f1c4 g8f6 f3g5", "Fried Liver Attack"],
    ["e2e4 e7e5 g1f3 b8c6 f1c4 f8c5", "Giuoco Piano (Italian)"],
    ["e2e4 e7e5 g1f3 b8c6 f1c4", "Italian Game"],
    ["e2e4 e7e5 g1f3 b8c6 f1b5 a7a6", "Ruy Lopez (Morphy Defense)"],
    ["e2e4 e7e5 g1f3 b8c6 f1b5", "Ruy Lopez (Spanish)"],
    ["e2e4 e7e5 g1f3 b8c6 d2d4", "Scotch Game"],
    ["e2e4 e7e5 g1f3 b8c6 b1c3 g8f6", "Four Knights Game"],
    ["e2e4 e7e5 g1f3 g8f6", "Petrov's Defense"],
    ["e2e4 e7e5 b1c3", "Vienna Game"],
    ["e2e4 e7e5 f2f4", "King's Gambit"],
    ["e2e4 e7e5 d1h5", "Wayward Queen Attack"],
    ["e2e4 e7e5", "Open Game (King's Pawn)"],
    ["e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4", "Sicilian Defense (Open)"],
    ["e2e4 c7c5", "Sicilian Defense"],
    ["e2e4 e7e6 d2d4 d7d5", "French Defense"],
    ["e2e4 e7e6", "French Defense"],
    ["e2e4 c7c6 d2d4 d7d5", "Caro-Kann Defense"],
    ["e2e4 c7c6", "Caro-Kann Defense"],
    ["e2e4 d7d5", "Scandinavian Defense"],
    ["e2e4 d7d6", "Pirc Defense"],
    ["d2d4 d7d5 c2c4 d5c4", "Queen's Gambit Accepted"],
    ["d2d4 d7d5 c2c4 e7e6", "Queen's Gambit Declined"],
    ["d2d4 d7d5 c2c4 c7c6", "Slav Defense"],
    ["d2d4 d7d5 c2c4", "Queen's Gambit"],
    ["d2d4 d7d5 c1f4", "London System"],
    ["d2d4 g8f6 c2c4 g7g6", "King's Indian Defense"],
    ["d2d4 g8f6 c2c4 e7e6 b1c3 f8b4", "Nimzo-Indian Defense"],
    ["d2d4 f7f5", "Dutch Defense"],
    ["d2d4", "Closed Game (Queen's Pawn)"],
    ["c2c4", "English Opening"],
    ["g1f3", "Réti Opening"],
    ["e2e4", "King's Pawn Opening"],
  ];

  function detectOpening(uciLog) {
    const joined = uciLog.join(" ");
    for (const [pref, name] of OPENING_NAMES) {
      if (joined === pref || joined.startsWith(pref + " ")) return name;
    }
    return uciLog.length ? "Custom / Middlegame" : "Starting Position";
  }

  function sqName(r, c) { return FILES[c] + (8 - r); }
  function fmtEval(cp) {
    if (Math.abs(cp) >= 25000) {
      const plies = Math.max(1, 29000 - Math.abs(cp));
      const m = Math.ceil(plies / 2);
      return (cp > 0 ? "M" : "-M") + m;
    }
    const v = cp / 100;
    return (v >= 0 ? "+" : "") + v.toFixed(1);
  }

  class FideChess {
    constructor(is960 = false) {
      this.tt = new Map();
      this.killers = Array.from({ length: 16 }, () => [null, null]);
      this.reset(is960);
    }

    reset(is960 = false) {
      this.is960 = !!is960;
      this.board = Array.from({ length: 8 }, () => Array(8).fill(""));
      const back = is960 ? FideChess.generate960Rank() : ["r", "n", "b", "q", "k", "b", "n", "r"];
      for (let c = 0; c < 8; c++) {
        this.board[0][c] = "b" + back[c];
        this.board[1][c] = "bp";
        this.board[6][c] = "wp";
        this.board[7][c] = "w" + back[c];
      }
      this.initBack = back.slice();
      this.turn = "w";
      this.castling = { wK: true, wQ: true, bK: true, bQ: true };
      this.initKingCol = back.indexOf("k");
      const rCols = back.map((p, i) => p === "r" ? i : -1).filter((i) => i >= 0);
      this.initRookQ = rCols[0];
      this.initRookK = rCols[1];
      this.ep = null;
      this.halfmove = 0;
      this.fullmove = 1;
      this.history = [];
      this.sanLog = [];
      this.uciLog = [];
      this.qualities = [];
      this.posCounts = {};
      this.result = null;
      this.tt.clear();
      this.recordPosition();
    }

    static generate960Rank() {
      const arr = Array(8).fill("");
      arr[[0, 2, 4, 6][Math.floor(Math.random() * 4)]] = "b";
      arr[[1, 3, 5, 7][Math.floor(Math.random() * 4)]] = "b";
      const empty = () => arr.map((v, i) => v ? -1 : i).filter((i) => i >= 0);
      let e = empty(); arr[e[Math.floor(Math.random() * e.length)]] = "q";
      e = empty(); arr[e[Math.floor(Math.random() * e.length)]] = "n";
      e = empty(); arr[e[Math.floor(Math.random() * e.length)]] = "n";
      e = empty().sort((a, b) => a - b);
      arr[e[0]] = "r"; arr[e[1]] = "k"; arr[e[2]] = "r";
      return arr;
    }

    posKey() {
      const bStr = this.board.map((row) => row.map((p) => p || ".").join("")).join("/");
      const cStr = (this.castling.wK ? "K" : "") + (this.castling.wQ ? "Q" : "") + (this.castling.bK ? "k" : "") + (this.castling.bQ ? "q" : "");
      const eStr = this.ep ? sqName(this.ep[0], this.ep[1]) : "-";
      return `${bStr} ${this.turn} ${cStr || "-"} ${eStr}`;
    }

    recordPosition() {
      const k = this.posKey();
      this.posCounts[k] = (this.posCounts[k] || 0) + 1;
    }

    snapshot() {
      return {
        board: this.board.map((r) => r.slice()),
        turn: this.turn,
        castling: { ...this.castling },
        ep: this.ep ? [this.ep[0], this.ep[1]] : null,
        halfmove: this.halfmove,
        fullmove: this.fullmove,
        result: this.result ? { ...this.result } : null,
      };
    }

    findKing(color) {
      const k = color + "k";
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) if (this.board[r][c] === k) return [r, c];
      return null;
    }

    isAttacked(r, c, byColor) {
      const pr = byColor === "w" ? r + 1 : r - 1;
      if (pr >= 0 && pr < 8) {
        if (c > 0 && this.board[pr][c - 1] === byColor + "p") return true;
        if (c < 7 && this.board[pr][c + 1] === byColor + "p") return true;
      }
      for (const [dr, dc] of [[-2,-1],[-2,1],[-1,-2],[-1,2],[1,-2],[1,2],[2,-1],[2,1]]) {
        const nr = r + dr, nc = c + dc;
        if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8 && this.board[nr][nc] === byColor + "n") return true;
      }
      for (let dr = -1; dr <= 1; dr++) for (let dc = -1; dc <= 1; dc++) {
        if (!dr && !dc) continue;
        const nr = r + dr, nc = c + dc;
        if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8 && this.board[nr][nc] === byColor + "k") return true;
      }
      for (const [dr, dc] of [[-1,-1],[-1,1],[1,-1],[1,1]]) {
        let nr = r + dr, nc = c + dc;
        while (nr >= 0 && nr < 8 && nc >= 0 && nc < 8) {
          const p = this.board[nr][nc];
          if (p) { if (p === byColor + "b" || p === byColor + "q") return true; break; }
          nr += dr; nc += dc;
        }
      }
      for (const [dr, dc] of [[-1,0],[1,0],[0,-1],[0,1]]) {
        let nr = r + dr, nc = c + dc;
        while (nr >= 0 && nr < 8 && nc >= 0 && nc < 8) {
          const p = this.board[nr][nc];
          if (p) { if (p === byColor + "r" || p === byColor + "q") return true; break; }
          nr += dr; nc += dc;
        }
      }
      return false;
    }

    inCheck(color) {
      const k = this.findKing(color);
      return k ? this.isAttacked(k[0], k[1], color === "w" ? "b" : "w") : false;
    }

    generatePseudoMoves(color) {
      const moves = [];
      const opp = color === "w" ? "b" : "w";
      for (let r = 0; r < 8; r++) {
        for (let c = 0; c < 8; c++) {
          const p = this.board[r][c];
          if (!p || p[0] !== color) continue;
          const t = p[1];
          if (t === "p") {
            const dir = color === "w" ? -1 : 1;
            const startR = color === "w" ? 6 : 1;
            const promR = color === "w" ? 0 : 7;
            const nr = r + dir;
            if (nr >= 0 && nr < 8) {
              if (!this.board[nr][c]) {
                if (nr === promR) for (const pr of ["q", "r", "b", "n"]) moves.push({ fr: r, fc: c, tr: nr, tc: c, promo: pr });
                else {
                  moves.push({ fr: r, fc: c, tr: nr, tc: c });
                  if (r === startR && !this.board[r + dir * 2][c]) moves.push({ fr: r, fc: c, tr: r + dir * 2, tc: c, dbl: true });
                }
              }
              for (const dc of [-1, 1]) {
                const nc = c + dc;
                if (nc < 0 || nc > 7) continue;
                const dst = this.board[nr][nc];
                if (dst && dst[0] === opp) {
                  if (nr === promR) for (const pr of ["q", "r", "b", "n"]) moves.push({ fr: r, fc: c, tr: nr, tc: nc, cap: true, promo: pr });
                  else moves.push({ fr: r, fc: c, tr: nr, tc: nc, cap: true });
                } else if (this.ep && this.ep[0] === nr && this.ep[1] === nc) {
                  moves.push({ fr: r, fc: c, tr: nr, tc: nc, cap: true, ep: true });
                }
              }
            }
          } else if (t === "n") {
            for (const [dr, dc] of [[-2,-1],[-2,1],[-1,-2],[-1,2],[1,-2],[1,2],[2,-1],[2,1]]) {
              const nr = r + dr, nc = c + dc;
              if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8 && (!this.board[nr][nc] || this.board[nr][nc][0] === opp)) {
                moves.push({ fr: r, fc: c, tr: nr, tc: nc, cap: !!this.board[nr][nc] });
              }
            }
          } else if (t === "b" || t === "r" || t === "q") {
            const dirs = t === "b" ? [[-1,-1],[-1,1],[1,-1],[1,1]] : t === "r" ? [[-1,0],[1,0],[0,-1],[0,1]] : [[-1,-1],[-1,1],[1,-1],[1,1],[-1,0],[1,0],[0,-1],[0,1]];
            for (const [dr, dc] of dirs) {
              let nr = r + dr, nc = c + dc;
              while (nr >= 0 && nr < 8 && nc >= 0 && nc < 8) {
                const dst = this.board[nr][nc];
                if (!dst) moves.push({ fr: r, fc: c, tr: nr, tc: nc });
                else { if (dst[0] === opp) moves.push({ fr: r, fc: c, tr: nr, tc: nc, cap: true }); break; }
                nr += dr; nc += dc;
              }
            }
          } else if (t === "k") {
            for (let dr = -1; dr <= 1; dr++) for (let dc = -1; dc <= 1; dc++) {
              if (!dr && !dc) continue;
              const nr = r + dr, nc = c + dc;
              if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8 && (!this.board[nr][nc] || this.board[nr][nc][0] === opp)) {
                moves.push({ fr: r, fc: c, tr: nr, tc: nc, cap: !!this.board[nr][nc] });
              }
            }
            const backR = color === "w" ? 7 : 0;
            if (r === backR && c === this.initKingCol && !this.isAttacked(backR, c, opp)) {
              for (const side of ["K", "Q"]) {
                if (!this.castling[color + side]) continue;
                const rookCol = side === "K" ? this.initRookK : this.initRookQ;
                if (this.board[backR][rookCol] !== color + "r") continue;
                const kDest = side === "K" ? 6 : 2;
                const rDest = side === "K" ? 5 : 3;
                const lo = Math.min(c, kDest, rookCol, rDest);
                const hi = Math.max(c, kDest, rookCol, rDest);
                let clear = true;
                for (let x = lo; x <= hi; x++) if (x !== c && x !== rookCol && this.board[backR][x]) { clear = false; break; }
                if (!clear) continue;
                const kLo = Math.min(c, kDest), kHi = Math.max(c, kDest);
                let safe = true;
                for (let x = kLo; x <= kHi; x++) if (this.isAttacked(backR, x, opp)) { safe = false; break; }
                if (safe) moves.push({ fr: backR, fc: c, tr: backR, tc: kDest, castle: side, rookFrom: rookCol, rookTo: rDest });
              }
            }
          }
        }
      }
      return moves;
    }

    applyRaw(m) {
      const undo = { snap: this.snapshot(), captured: this.board[m.tr][m.tc] };
      const piece = this.board[m.fr][m.fc];
      const color = piece[0];
      this.board[m.fr][m.fc] = "";
      if (m.castle) {
        this.board[m.fr][m.rookFrom] = "";
        this.board[m.tr][m.tc] = color + "k";
        this.board[m.tr][m.rookTo] = color + "r";
      } else {
        if (m.ep) { undo.epCap = this.board[m.fr][m.tc]; this.board[m.fr][m.tc] = ""; }
        this.board[m.tr][m.tc] = m.promo ? color + m.promo : piece;
      }
      if (piece === "wk") { this.castling.wK = false; this.castling.wQ = false; }
      if (piece === "bk") { this.castling.bK = false; this.castling.bQ = false; }
      if (m.fr === 7 && m.fc === this.initRookK) this.castling.wK = false;
      if (m.fr === 7 && m.fc === this.initRookQ) this.castling.wQ = false;
      if (m.fr === 0 && m.fc === this.initRookK) this.castling.bK = false;
      if (m.fr === 0 && m.fc === this.initRookQ) this.castling.bQ = false;
      if (m.tr === 7 && m.tc === this.initRookK) this.castling.wK = false;
      if (m.tr === 7 && m.tc === this.initRookQ) this.castling.wQ = false;
      if (m.tr === 0 && m.tc === this.initRookK) this.castling.bK = false;
      if (m.tr === 0 && m.tc === this.initRookQ) this.castling.bQ = false;
      this.ep = m.dbl ? [(m.fr + m.tr) / 2, m.fc] : null;
      this.halfmove = (piece[1] === "p" || m.cap) ? 0 : this.halfmove + 1;
      if (color === "b") this.fullmove += 1;
      this.turn = color === "w" ? "b" : "w";
      return undo;
    }

    revertRaw(undo) {
      const s = undo.snap;
      this.board = s.board; this.turn = s.turn; this.castling = s.castling;
      this.ep = s.ep; this.halfmove = s.halfmove; this.fullmove = s.fullmove; this.result = s.result;
    }

    legalMoves(color = this.turn) {
      const out = [];
      for (const m of this.generatePseudoMoves(color)) {
        const u = this.applyRaw(m);
        if (!this.inCheck(color)) out.push(m);
        this.revertRaw(u);
      }
      return out;
    }

    formatSAN(m, allLegal) {
      if (m.castle === "K") return "0-0";
      if (m.castle === "Q") return "0-0-0";
      const piece = this.board[m.fr][m.fc];
      const t = piece[1];
      let san = "";
      if (t !== "p") {
        san += t.toUpperCase();
        const ambig = allLegal.filter((x) => !x.castle && this.board[x.fr][x.fc] === piece && x.tr === m.tr && x.tc === m.tc && (x.fr !== m.fr || x.fc !== m.fc));
        if (ambig.length) {
          if (!ambig.some((x) => x.fc === m.fc)) san += FILES[m.fc];
          else if (!ambig.some((x) => x.fr === m.fr)) san += (8 - m.fr);
          else san += sqName(m.fr, m.fc);
        }
      } else if (m.cap) san += FILES[m.fc];
      if (m.cap) san += "x";
      san += sqName(m.tr, m.tc);
      if (m.promo) san += m.promo.toUpperCase();
      if (m.ep) san += " e.p.";
      return san;
    }

    isDeadPosition() {
      const pieces = [];
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
        const p = this.board[r][c];
        if (p && p[1] !== "k") pieces.push({ p, r, c });
      }
      if (pieces.length === 0) return true;
      if (pieces.length === 1 && (pieces[0].p[1] === "b" || pieces[0].p[1] === "n")) return true;
      if (pieces.length === 2 && pieces[0].p[1] === "b" && pieces[1].p[1] === "b" && pieces[0].p[0] !== pieces[1].p[0]) {
        return ((pieces[0].r + pieces[0].c) % 2) === ((pieces[1].r + pieces[1].c) % 2);
      }
      return false;
    }

    getCaptured(boardOverride = this.board) {
      const start = { p: 8, n: 2, b: 2, r: 2, q: 1 };
      const cw = { p: 0, n: 0, b: 0, r: 0, q: 0 };
      const cb = { p: 0, n: 0, b: 0, r: 0, q: 0 };
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
        const p = boardOverride[r][c];
        if (!p || p[1] === "k") continue;
        if (p[0] === "w") cw[p[1]]++; else cb[p[1]]++;
      }
      const order = ["q", "r", "b", "n", "p"];
      const byWhite = [], byBlack = [];
      let wMat = 0, bMat = 0;
      for (const k of order) {
        wMat += cw[k] * CAP_VAL[k];
        bMat += cb[k] * CAP_VAL[k];
        for (let i = 0; i < Math.max(0, start[k] - cb[k]); i++) byWhite.push("b" + k);
        for (let i = 0; i < Math.max(0, start[k] - cw[k]); i++) byBlack.push("w" + k);
      }
      return { byWhite, byBlack, diff: wMat - bMat };
    }

    makeMove(moveOrUci) {
      if (this.result) return null;
      const legal = this.legalMoves(this.turn);
      let m = moveOrUci;
      if (typeof moveOrUci === "string") {
        const clean = moveOrUci.trim().toLowerCase();
        m = legal.find((x) => this.moveToUci(x) === clean) ||
            legal.find((x) => this.formatSAN(x, legal).toLowerCase().replace(/[+#\s.]/g, "") === clean.replace(/[+#\s.]/g, ""));
      }
      if (!m) return null;
      const sanBase = this.formatSAN(m, legal);
      const uci = this.moveToUci(m);
      const isCap = !!m.cap;
      const isCastle = !!m.castle;
      const isPromo = !!m.promo;
      const undo = this.applyRaw(m);
      const nextLegal = this.legalMoves(this.turn);
      const check = this.inCheck(this.turn);
      let suffix = "";
      if (nextLegal.length === 0) {
        if (check) {
          suffix = "#";
          this.result = { winner: this.turn === "w" ? "b" : "w", reason: "Checkmate (FIDE Art. 5.1.a)" };
        } else {
          this.result = { winner: "draw", reason: "Stalemate (FIDE Art. 5.2.a)" };
        }
      } else {
        if (check) suffix = "+";
        if (this.isDeadPosition()) this.result = { winner: "draw", reason: "Dead position (FIDE Art. 5.2.b)" };
        else if (this.halfmove >= 100) this.result = { winner: "draw", reason: "50-move rule (FIDE Art. 9.3)" };
      }
      const san = sanBase + suffix;
      this.recordPosition();
      if (!this.result && this.posCounts[this.posKey()] >= 3) {
        this.result = { winner: "draw", reason: "Threefold repetition (FIDE Art. 9.2)" };
      }
      this.history.push({ undo, uci, san, key: this.posKey(), lastMove: [m.fr, m.fc, m.tr, m.tc], boardAfter: this.board.map((r) => r.slice()), check, cap: isCap, castle: isCastle, promo: isPromo });
      this.sanLog.push(san);
      this.uciLog.push(uci);
      return { san, uci, result: this.result, check, cap: isCap, castle: isCastle, promo: isPromo };
    }

    undoMove() {
      const h = this.history.pop();
      if (!h) return false;
      this.posCounts[h.key] = Math.max(0, (this.posCounts[h.key] || 1) - 1);
      this.revertRaw(h.undo);
      this.sanLog.pop();
      this.uciLog.pop();
      this.qualities.pop();
      return true;
    }

    moveToUci(m) { return sqName(m.fr, m.fc) + sqName(m.tr, m.tc) + (m.promo || ""); }

    toFEN() {
      const rows = this.board.map((r) => {
        let s = "", empty = 0;
        for (const p of r) {
          if (!p) empty++;
          else { if (empty) { s += empty; empty = 0; } s += p[0] === "w" ? p[1].toUpperCase() : p[1]; }
        }
        if (empty) s += empty;
        return s;
      }).join("/");
      const cStr = (this.castling.wK ? "K" : "") + (this.castling.wQ ? "Q" : "") + (this.castling.bK ? "k" : "") + (this.castling.bQ ? "q" : "") || "-";
      const epStr = this.ep ? sqName(this.ep[0], this.ep[1]) : "-";
      return `${rows} ${this.turn} ${cStr} ${epStr} ${this.halfmove} ${this.fullmove}`;
    }

    toPGN(botName = "LumenDesk AI") {
      const res = !this.result ? "*" : this.result.winner === "draw" ? "1/2-1/2" : this.result.winner === "w" ? "1-0" : "0-1";
      const hdr = [
        `[Event "LumenDesk FIDE Arena"]`,
        `[Site "Local Offline"]`,
        `[Date "${new Date().toISOString().slice(0, 10).replace(/-/g, ".")}"]`,
        `[White "${aiSide === "w" ? botName : "You"}"]`,
        `[Black "${aiSide === "b" ? botName : "You"}"]`,
        `[Opening "${detectOpening(this.uciLog)}"]`,
        `[Result "${res}"]`,
      ];
      if (this.is960) hdr.push(`[Variant "Chess960"]`);
      const pairs = [];
      for (let i = 0; i < this.sanLog.length; i += 2) {
        pairs.push(`${Math.floor(i / 2) + 1}. ${this.sanLog[i]}${this.sanLog[i + 1] ? " " + this.sanLog[i + 1] : ""}`);
      }
      return hdr.join("\n") + "\n\n" + (pairs.join(" ") || "*") + " " + res;
    }

    evaluate() {
      let score = 0, nonPawn = 0, wB = 0, bB = 0;
      const wPawns = Array(8).fill(0), bPawns = Array(8).fill(0);
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
        const p = this.board[r][c];
        if (!p) continue;
        if (p[1] === "p") { if (p[0] === "w") wPawns[c]++; else bPawns[c]++; }
        else if (p[1] !== "k") {
          nonPawn++;
          if (p === "wb") wB++;
          if (p === "bb") bB++;
        }
      }
      const endgame = nonPawn <= 6;
      if (wB >= 2) score += 32;
      if (bB >= 2) score -= 32;
      for (let c = 0; c < 8; c++) {
        if (wPawns[c] > 1) score -= 12 * (wPawns[c] - 1);
        if (bPawns[c] > 1) score += 12 * (bPawns[c] - 1);
      }
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
        const p = this.board[r][c];
        if (!p) continue;
        const w = p[0] === "w", t = p[1];
        const idx = w ? r * 8 + c : (7 - r) * 8 + c;
        let pst = 0;
        if (t === "p") {
          pst = PST_P[idx];
          // Passed pawn bonus!
          let passed = true;
          const oppP = w ? "bp" : "wp";
          const startR = w ? r - 1 : r + 1;
          const step = w ? -1 : 1;
          for (let rr = startR; rr >= 0 && rr < 8 && passed; rr += step) {
            for (let cc = Math.max(0, c - 1); cc <= Math.min(7, c + 1); cc++) {
              if (this.board[rr][cc] === oppP) { passed = false; break; }
            }
          }
          if (passed) pst += (w ? 7 - r : r) * 14;
        } else if (t === "n") pst = PST_N[idx];
        else if (t === "b") pst = PST_B[idx];
        else if (t === "r") {
          pst = PST_R[idx];
          const myP = w ? wPawns[c] : bPawns[c];
          const opP = w ? bPawns[c] : wPawns[c];
          if (myP === 0) pst += opP === 0 ? 22 : 11;
        } else if (t === "q") pst = PST_Q[idx];
        else if (t === "k") pst = endgame ? PST_K_EG[idx] : PST_K_MG[idx];
        score += w ? (MAT[t] + pst) : -(MAT[t] + pst);
      }
      return this.turn === "w" ? score : -score;
    }

    scoreMoveOrder(m, ply, ttUci) {
      const uci = this.moveToUci(m);
      if (ttUci && uci === ttUci) return 100000;
      let s = 0;
      if (m.cap) {
        const victim = this.board[m.tr][m.tc] ? MAT[this.board[m.tr][m.tc][1]] : 100;
        const attacker = MAT[this.board[m.fr][m.fc][1]];
        s += 10000 + victim * 10 - attacker;
      }
      if (m.promo) s += 9000 + MAT[m.promo];
      if (ply < this.killers.length) {
        if (this.killers[ply][0] === uci) s += 4000;
        else if (this.killers[ply][1] === uci) s += 3500;
      }
      if (m.castle) s += 300;
      return s;
    }

    quiescence(alpha, beta, qDepth) {
      const stand = this.evaluate();
      if (stand >= beta) return beta;
      if (stand > alpha) alpha = stand;
      if (qDepth <= 0) return stand;
      const caps = this.legalMoves(this.turn).filter((m) => m.cap || m.promo);
      caps.sort((a, b) => this.scoreMoveOrder(b, 99, null) - this.scoreMoveOrder(a, 99, null));
      for (const m of caps) {
        const u = this.applyRaw(m);
        const sc = -this.quiescence(-beta, -alpha, qDepth - 1);
        this.revertRaw(u);
        if (sc >= beta) return beta;
        if (sc > alpha) alpha = sc;
      }
      return alpha;
    }

    negamax(depth, alpha, beta, ply, deadline) {
      if (deadline && (ply & 1) === 0 && Date.now() > deadline) return this.evaluate();
      const moves = this.legalMoves(this.turn);
      if (moves.length === 0) return this.inCheck(this.turn) ? -29000 + ply : 0;
      if (this.halfmove >= 100 || this.isDeadPosition()) return 0;
      if (depth <= 0) return this.quiescence(alpha, beta, 3);

      const alphaOrig = alpha;
      const key = this.posKey();
      const ttHit = this.tt.get(key);
      if (ttHit && ttHit.depth >= depth) {
        if (ttHit.flag === 0) return ttHit.score;
        if (ttHit.flag === 1 && ttHit.score > alpha) alpha = ttHit.score;
        else if (ttHit.flag === 2 && ttHit.score < beta) beta = ttHit.score;
        if (alpha >= beta) return ttHit.score;
      }
      const ttUci = ttHit ? ttHit.best : null;
      moves.sort((a, b) => this.scoreMoveOrder(b, ply, ttUci) - this.scoreMoveOrder(a, ply, ttUci));

      let best = -Infinity, bestUci = this.moveToUci(moves[0]);
      for (const m of moves) {
        const u = this.applyRaw(m);
        const sc = -this.negamax(depth - 1, -beta, -alpha, ply + 1, deadline);
        this.revertRaw(u);
        if (sc > best) { best = sc; bestUci = this.moveToUci(m); }
        if (sc > alpha) alpha = sc;
        if (alpha >= beta) {
          if (!m.cap && ply < this.killers.length) {
            this.killers[ply][1] = this.killers[ply][0];
            this.killers[ply][0] = this.moveToUci(m);
          }
          break;
        }
      }
      if (this.tt.size > 40000) this.tt.clear();
      const flag = best <= alphaOrig ? 2 : (best >= beta ? 1 : 0);
      this.tt.set(key, { depth, score: best, flag, best: bestUci });
      return best;
    }

    bestMove(level = 3) {
      const legal = this.legalMoves(this.turn);
      if (!legal.length) return null;
      if (!this.is960 && level >= 2) {
        const book = OPENING_BOOK[this.uciLog.join(" ")];
        if (book && book.length) {
          const valid = book.map((u) => legal.find((m) => this.moveToUci(m) === u)).filter(Boolean);
          if (valid.length) return { move: valid[Math.floor(Math.random() * valid.length)], evalCp: 0, book: true, depth: 0 };
        }
      }
      const maxDepth = Math.max(1, Math.min(4, Number(level) || 3));
      const deadline = maxDepth >= 4 ? Date.now() + 1400 : 0;
      let bestM = legal[0], bestScore = 0, usedDepth = 1;
      for (let d = 1; d <= maxDepth; d++) {
        if (deadline && Date.now() > deadline && d > 2) break;
        const ttHit = this.tt.get(this.posKey());
        legal.sort((a, b) => this.scoreMoveOrder(b, 0, ttHit?.best || null) - this.scoreMoveOrder(a, 0, ttHit?.best || null));
        let curBest = legal[0], curScore = -Infinity, alpha = -Infinity;
        for (const m of legal) {
          const u = this.applyRaw(m);
          const sc = -this.negamax(d - 1, -Infinity, -alpha, 1, deadline);
          this.revertRaw(u);
          const jitter = maxDepth === 1 ? (Math.random() - 0.5) * 110 : 0;
          if (sc + jitter > curScore) { curScore = sc + jitter; curBest = m; }
          if (sc > alpha) alpha = sc;
        }
        bestM = curBest; bestScore = curScore; usedDepth = d;
      }
      return { move: bestM, evalCp: Math.round(this.turn === "w" ? bestScore : -bestScore), depth: usedDepth };
    }
  }

  // ---- Crisp WebAudio Move Sounds (Zero External Files) ----
  let audioCtx = null;
  let muted = false;
  try { muted = localStorage.getItem("ld_chess_mute") === "1"; } catch (_) {}
  function playSfx(kind) {
    if (muted || typeof window === "undefined") return;
    try {
      audioCtx = audioCtx || new (window.AudioContext || window.webkitAudioContext)();
      if (audioCtx.state === "suspended") audioCtx.resume();
      const now = audioCtx.currentTime;
      const tone = (freq, endFreq, dur, type, vol, delay = 0) => {
        const o = audioCtx.createOscillator(), g = audioCtx.createGain();
        o.type = type; o.frequency.setValueAtTime(freq, now + delay);
        if (endFreq) o.frequency.exponentialRampToValueAtTime(endFreq, now + delay + dur);
        g.gain.setValueAtTime(0.001, now + delay);
        g.gain.linearRampToValueAtTime(vol, now + delay + 0.006);
        g.gain.exponentialRampToValueAtTime(0.001, now + delay + dur);
        o.connect(g); g.connect(audioCtx.destination);
        o.start(now + delay); o.stop(now + delay + dur + 0.01);
      };
      if (kind === "move") tone(210, 95, 0.065, "triangle", 0.22);
      else if (kind === "capture") { tone(310, 75, 0.085, "sawtooth", 0.16); tone(140, 60, 0.09, "triangle", 0.22, 0.01); }
      else if (kind === "castle") { tone(220, 100, 0.06, "triangle", 0.2); tone(250, 110, 0.06, "triangle", 0.2, 0.075); }
      else if (kind === "check") { tone(660, 440, 0.12, "sine", 0.18); tone(880, 520, 0.11, "triangle", 0.10, 0.04); }
      else if (kind === "promo") { tone(523, 784, 0.14, "sine", 0.18); tone(784, 1046, 0.18, "triangle", 0.14, 0.08); }
      else if (kind === "end") { tone(523, 523, 0.16, "triangle", 0.18); tone(659, 659, 0.16, "triangle", 0.18, 0.11); tone(784, 784, 0.30, "triangle", 0.20, 0.22); }
    } catch (_) {}
  }

  // ---- Interactive Chess.com-Grade Arena Controller ----
  const game = new FideChess(false);
  let themeKey = "green";
  try { const t = localStorage.getItem("ld_chess_theme"); if (t && THEMES[t]) themeKey = t; } catch (_) {}
  let selected = null;
  let flipped = false;
  let aiSide = "b";
  let whiteMs = 600_000, blackMs = 600_000, incMs = 5_000;
  let clockTimer = null;
  let viewPly = null; // null = live head; 0..N = history review
  let pendingPromo = null; // { moves: [...], r, c }
  let hintArrow = null; // [fr, fc, tr, tc]
  let userArrows = []; // [{fr,fc,tr,tc,color}]
  let userHighlights = new Set(); // "r,c"
  let rightDownSq = null;
  let dragState = null; // { fr, fc, ghost, active }
  let lastEvalWhiteCp = 0;
  let coachNote = "Tap or drag a piece to start playing!";
  let coachBadge = "";
  let uiBuilt = false;

  const CSS = `
#chessModal{display:none;position:fixed;inset:0;z-index:9998;background:rgba(12,12,11,0.82);backdrop-filter:blur(10px);align-items:center;justify-content:center;padding:14px;font-family:-apple-system,'Segoe UI',system-ui,sans-serif;color:#f1f0ec;}
.ldc-shell{width:min(980px,97vw);max-height:95vh;display:grid;grid-template-columns:28px minmax(280px,540px) minmax(270px,1fr);gap:12px;background:#302e2b;border:1px solid rgba(255,255,255,0.09);border-radius:14px;padding:14px;box-shadow:0 28px 80px rgba(0,0,0,0.68);overflow:auto;}
@media(max-width:860px){.ldc-shell{grid-template-columns:22px 1fr;}.ldc-rail{grid-column:1 / -1;}}
.ldc-eval{position:relative;background:#262421;border-radius:5px;overflow:hidden;border:1px solid rgba(255,255,255,0.08);min-height:280px;display:flex;flex-direction:column;}
.ldc-eval-white{position:absolute;bottom:0;left:0;right:0;height:50%;background:#ffffff;transition:height .28s ease;}
.ldc-eval-white.flipped{bottom:auto;top:0;}
.ldc-eval-lbl{position:absolute;left:0;right:0;text-align:center;font-size:9.5px;font-weight:800;z-index:2;letter-spacing:-0.3px;padding:3px 0;pointer-events:none;}
.ldc-board-col{display:flex;flex-direction:column;gap:7px;min-width:0;}
.ldc-plate{display:flex;align-items:center;justify-content:space-between;gap:8px;padding:5px 8px;background:#262421;border-radius:8px;}
.ldc-who{display:flex;align-items:center;gap:8px;min-width:0;}
.ldc-avatar{width:32px;height:32px;border-radius:6px;display:flex;align-items:center;justify-content:center;font-weight:800;font-size:15px;color:#fff;flex-shrink:0;box-shadow:inset 0 -2px 0 rgba(0,0,0,0.28);}
.ldc-name{font-size:13px;font-weight:700;color:#f4f3ef;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;}
.ldc-rating{font-size:11px;color:#a8a49c;font-weight:600;margin-left:4px;}
.ldc-caps{display:flex;align-items:center;gap:1px;min-height:16px;margin-top:1px;flex-wrap:wrap;}
.ldc-caps .ldc-piece-svg{width:14px;height:14px;opacity:.92;}
.ldc-mat{font-size:11px;color:#c2bfb8;font-weight:700;margin-left:4px;}
.ldc-clock{font-family:'SF Mono',Consolas,ui-monospace,monospace;font-size:16px;font-weight:800;padding:5px 10px;border-radius:6px;min-width:74px;text-align:center;transition:background .15s,color .15s;}
.ldc-clock.w{background:#9e9c96;color:#262421;}.ldc-clock.w.act{background:#ffffff;color:#1b1a18;box-shadow:0 0 0 2px #81b64c;}
.ldc-clock.b{background:#211f1c;color:#98948c;border:1px solid rgba(255,255,255,0.08);}.ldc-clock.b.act{background:#12110f;color:#ffffff;box-shadow:0 0 0 2px #81b64c;}
.ldc-clock.low{background:#ca3431 !important;color:#fff !important;}
.ldc-board-wrap{position:relative;width:100%;aspect-ratio:1/1;border-radius:6px;overflow:hidden;box-shadow:0 12px 32px rgba(0,0,0,0.45);user-select:none;-webkit-user-select:none;touch-action:none;}
.ldc-board{display:grid;grid-template-columns:repeat(8,1fr);grid-template-rows:repeat(8,1fr);width:100%;height:100%;}
.ldc-sq{position:relative;display:flex;align-items:center;justify-content:center;cursor:pointer;padding:0;border:none;outline:none;transition:background-color .08s;}
.ldc-sq .ldc-piece-svg{width:88%;height:88%;pointer-events:none;filter:drop-shadow(0 2px 2px rgba(0,0,0,0.28));}
.ldc-coord{position:absolute;font-size:10px;font-weight:800;pointer-events:none;line-height:1;}
.ldc-coord.rank{top:3px;left:4px;}.ldc-coord.file{bottom:2px;right:4px;}
.ldc-dot{position:absolute;width:30%;height:30%;border-radius:999px;background:rgba(0,0,0,0.18);pointer-events:none;}
.ldc-ring{position:absolute;width:88%;height:88%;border-radius:999px;border:5px solid rgba(0,0,0,0.18);box-sizing:border-box;pointer-events:none;}
.ldc-hl{position:absolute;inset:0;background:rgba(235,97,80,0.68);pointer-events:none;}
.ldc-arrows{position:absolute;inset:0;width:100%;height:100%;pointer-events:none;z-index:4;}
.ldc-promo{position:absolute;z-index:10;background:#ffffff;border-radius:8px;box-shadow:0 14px 36px rgba(0,0,0,0.65);display:flex;flex-direction:column;overflow:hidden;border:2px solid #81b64c;}
.ldc-promo button{width:54px;height:54px;background:#fff;border:none;cursor:pointer;display:flex;align-items:center;justify-content:center;padding:4px;}
.ldc-promo button:hover{background:#e7f2da;}.ldc-promo .ldc-piece-svg{width:42px;height:42px;}
.ldc-banner{position:absolute;inset:0;z-index:9;background:rgba(20,19,17,0.72);backdrop-filter:blur(4px);display:flex;align-items:center;justify-content:center;padding:16px;}
.ldc-banner-card{background:#262421;border:1px solid rgba(255,255,255,0.14);border-radius:12px;padding:18px 22px;text-align:center;max-width:300px;box-shadow:0 20px 50px rgba(0,0,0,0.6);}
.ldc-banner-card h3{margin:0 0 6px;font-size:20px;color:#fff;}
.ldc-banner-card p{margin:0 0 14px;font-size:12px;color:#bab6ae;}
.ldc-drag-ghost{position:fixed;width:62px;height:62px;pointer-events:none;z-index:10050;transform:translate(-50%,-50%);filter:drop-shadow(0 8px 14px rgba(0,0,0,0.5));}
.ldc-drag-ghost .ldc-piece-svg{width:100%;height:100%;}
.ldc-rail{display:flex;flex-direction:column;gap:8px;background:#262421;border-radius:10px;padding:12px;min-width:0;max-height:82vh;}
.ldc-rhead{display:flex;align-items:center;justify-content:space-between;gap:6px;}
.ldc-rhead strong{font-size:15px;color:#fff;letter-spacing:-0.2px;}
.ldc-iconbtn{background:#3a3834;border:1px solid rgba(255,255,255,0.08);color:#f1f0ec;border-radius:6px;padding:5px 8px;font-size:12px;font-weight:700;cursor:pointer;}
.ldc-iconbtn:hover{background:#4b4843;}
.ldc-opening{font-size:11.5px;color:#b8b4ac;background:#1e1c19;border-radius:7px;padding:6px 9px;display:flex;justify-content:space-between;gap:6px;align-items:center;}
.ldc-coach{font-size:12px;line-height:1.38;background:#35332f;border-left:3px solid #81b64c;border-radius:7px;padding:7px 9px;color:#ecebe6;}
.ldc-qbadge{display:inline-block;padding:1px 5px;border-radius:4px;font-size:10px;font-weight:800;margin-right:4px;color:#fff;}
.ldc-controls{display:grid;grid-template-columns:1fr 1fr;gap:6px;}
.ldc-controls select{background:#3a3834;color:#f4f3ef;border:1px solid rgba(255,255,255,0.1);border-radius:6px;padding:6px 7px;font-size:11.5px;font-weight:600;cursor:pointer;}
.ldc-moves{flex:1;min-height:120px;max-height:250px;overflow:auto;background:#1f1e1b;border-radius:7px;padding:4px 0;font-size:12px;}
.ldc-mrow{display:grid;grid-template-columns:34px 1fr 1fr;padding:2px 8px;align-items:center;}
.ldc-mrow:nth-child(even){background:rgba(255,255,255,0.025);}
.ldc-mnum{color:#7f7c75;font-size:11px;font-weight:700;}
.ldc-mbtn{background:transparent;border:none;color:#eae8e2;text-align:left;padding:3px 6px;border-radius:4px;font-weight:700;cursor:pointer;font-size:12px;}
.ldc-mbtn:hover{background:#3a3834;}.ldc-mbtn.cur{background:#4f4c46;color:#fff;box-shadow:inset 0 -2px 0 #81b64c;}
.ldc-nav{display:grid;grid-template-columns:repeat(4,1fr);gap:5px;}
.ldc-btn-play{background:#81b64c;color:#fff;border:none;border-radius:7px;padding:9px 10px;font-weight:800;font-size:13px;cursor:pointer;box-shadow:0 3px 0 #537b31;}
.ldc-btn-play:hover{background:#93c55c;}
.ldc-btn-row{display:flex;gap:5px;flex-wrap:wrap;}
.ldc-btn-sec{flex:1;min-width:56px;background:#3a3834;color:#ebe9e3;border:1px solid rgba(255,255,255,0.08);border-radius:6px;padding:6px 7px;font-size:11px;font-weight:700;cursor:pointer;}
.ldc-btn-sec:hover{background:#4b4843;}
.ldc-btn-danger{background:#6b2b2c;color:#ffdada;border:1px solid rgba(255,120,120,0.2);}
.ldc-btn-danger:hover{background:#8a3334;}
.ldc-toast{font-size:11px;color:#9df3b3;min-height:14px;text-align:center;}
`;

  function buildUI() {
    if (uiBuilt) return;
    const modal = document.getElementById("chessModal");
    if (!modal || typeof document === "undefined") return;
    if (!document.getElementById("ldcStyle")) {
      const st = document.createElement("style");
      st.id = "ldcStyle";
      st.textContent = CSS;
      document.head.appendChild(st);
    }
    modal.innerHTML = `
<div class="ldc-shell">
  <div class="ldc-eval" title="Position Evaluation">
    <div id="ldcEvalWhite" class="ldc-eval-white"></div>
    <div id="ldcEvalLbl" class="ldc-eval-lbl" style="top:3px;color:#fff;">0.0</div>
  </div>
  <div class="ldc-board-col">
    <div class="ldc-plate" id="ldcTopPlate">
      <div class="ldc-who"><div id="ldcTopAv" class="ldc-avatar">N</div><div><div><span id="ldcTopName" class="ldc-name">Nelson</span><span id="ldcTopRat" class="ldc-rating">(1600)</span></div><div id="ldcTopCaps" class="ldc-caps"></div></div></div>
      <div id="ldcTopClk" class="ldc-clock b">10:00</div>
    </div>
    <div class="ldc-board-wrap" id="ldcBoardWrap">
      <div id="chessBoard" class="ldc-board"></div>
      <svg id="ldcArrows" class="ldc-arrows" viewBox="0 0 800 800"></svg>
      <div id="ldcPromo" class="ldc-promo" style="display:none;"></div>
      <div id="ldcBanner" class="ldc-banner" style="display:none;">
        <div class="ldc-banner-card">
          <h3 id="ldcBanTitle">Checkmate!</h3>
          <p id="ldcBanSub">White wins</p>
          <div class="ldc-btn-row" style="justify-content:center;">
            <button id="ldcBanNew" class="ldc-btn-play" style="flex:1;">Rematch</button>
            <button id="ldcBanPgn" class="ldc-btn-sec">Copy PGN</button>
          </div>
        </div>
      </div>
    </div>
    <div class="ldc-plate" id="ldcBotPlate">
      <div class="ldc-who"><div id="ldcBotAv" class="ldc-avatar" style="background:#1894f5;">Y</div><div><div><span id="ldcBotName" class="ldc-name">You</span><span id="ldcBotRat" class="ldc-rating">(Live)</span></div><div id="ldcBotCaps" class="ldc-caps"></div></div></div>
      <div id="ldcBotClk" class="ldc-clock w act">10:00</div>
    </div>
  </div>
  <div class="ldc-rail">
    <div class="ldc-rhead">
      <strong>♟ LumenDesk Chess</strong>
      <div style="display:flex;gap:4px;">
        <button id="ldcMuteBtn" class="ldc-iconbtn" title="Mute/Unmute Sounds">${muted ? "🔇" : "🔊"}</button>
        <button id="closeChessBtn" class="ldc-iconbtn" title="Close">✕</button>
      </div>
    </div>
    <div class="ldc-opening"><span id="ldcOpening">Starting Position</span><span id="ldcVariant" style="color:#81b64c;font-weight:700;">FIDE</span></div>
    <div id="ldcCoach" class="ldc-coach"><span id="chessStatus">White to move</span></div>
    <div class="ldc-controls">
      <select id="chessDiffSel" title="Opponent Strength">
        <option value="1">Martin · 800 (Casual)</option>
        <option value="2">Isabel · 1200 (Club)</option>
        <option value="3" selected>Nelson · 1600 (Strong)</option>
        <option value="4">Carbon · 2050 (Master)</option>
      </select>
      <select id="chessSideSel" title="Your Side">
        <option value="b" selected>Play White</option>
        <option value="w">Play Black</option>
      </select>
      <select id="chessTcSel" title="Time Control">
        <option value="60,0">Bullet 1+0</option>
        <option value="180,2">Blitz 3+2</option>
        <option value="300,0">Blitz 5+0</option>
        <option value="600,5" selected>Rapid 10+5</option>
        <option value="900,10">Rapid 15+10</option>
        <option value="3600,0">Classical 60m</option>
      </select>
      <select id="ldcThemeSel" title="Board Theme">
        <option value="green">Green (Classic)</option>
        <option value="wood">Tournament Wood</option>
        <option value="icy">Icy Sea</option>
        <option value="glass">Lumen Glass</option>
      </select>
    </div>
    <div id="chessMoves" class="ldc-moves"></div>
    <div class="ldc-nav">
      <button id="ldcFirst" class="ldc-btn-sec" title="Start">|◀</button>
      <button id="ldcPrev" class="ldc-btn-sec" title="Back">◀</button>
      <button id="ldcNext" class="ldc-btn-sec" title="Forward">▶</button>
      <button id="ldcLast" class="ldc-btn-sec" title="Live">▶|</button>
    </div>
    <div class="ldc-btn-row">
      <button id="chessNewBtn" class="ldc-btn-play" style="flex:1.4;">New Game</button>
      <button id="chess960Btn" class="ldc-btn-sec">960</button>
      <button id="chessHintBtn" class="ldc-btn-sec">💡 Hint</button>
    </div>
    <div class="ldc-btn-row">
      <button id="chessUndoBtn" class="ldc-btn-sec">↩ Undo</button>
      <button id="chessFlipBtn" class="ldc-btn-sec">⇅ Flip</button>
      <button id="chessDrawBtn" class="ldc-btn-sec">½ Draw</button>
      <button id="chessResignBtn" class="ldc-btn-sec ldc-btn-danger">Resign</button>
    </div>
    <div class="ldc-btn-row">
      <button id="ldcPgnBtn" class="ldc-btn-sec">Copy PGN</button>
      <button id="ldcFenBtn" class="ldc-btn-sec">Copy FEN</button>
    </div>
    <div id="ldcToast" class="ldc-toast">Right-click drag draws arrows · Drag or click pieces</div>
  </div>
</div>`;
    uiBuilt = true;
    const thSel = document.getElementById("ldcThemeSel");
    if (thSel) { thSel.value = themeKey; thSel.onchange = () => { themeKey = thSel.value; try { localStorage.setItem("ld_chess_theme", themeKey); } catch (_) {} renderBoard(); }; }
    const g = (id, fn) => { const el = document.getElementById(id); if (el) el.onclick = fn; };
    g("closeChessBtn", () => global.LumenChess.close());
    g("chessNewBtn", () => newGame(false));
    g("ldcBanNew", () => newGame(game.is960));
    g("chess960Btn", () => newGame(true));
    g("chessHintBtn", () => global.LumenChess.hint());
    g("chessUndoBtn", () => global.LumenChess.undo());
    g("chessFlipBtn", () => global.LumenChess.flip());
    g("chessDrawBtn", () => global.LumenChess.offerDraw());
    g("chessResignBtn", () => global.LumenChess.resign());
    g("ldcMuteBtn", () => { muted = !muted; try { localStorage.setItem("ld_chess_mute", muted ? "1" : "0"); } catch (_) {} document.getElementById("ldcMuteBtn").textContent = muted ? "🔇" : "🔊"; });
    g("ldcFirst", () => { viewPly = 0; renderBoard(); updateHud(); });
    g("ldcPrev", () => { const cur = viewPly === null ? game.history.length : viewPly; viewPly = Math.max(0, cur - 1); if (viewPly === game.history.length) viewPly = null; renderBoard(); updateHud(); });
    g("ldcNext", () => { if (viewPly === null) return; viewPly = Math.min(game.history.length, viewPly + 1); if (viewPly >= game.history.length) viewPly = null; renderBoard(); updateHud(); });
    g("ldcLast", () => { viewPly = null; renderBoard(); updateHud(); });
    const copyTxt = (txt, okMsg) => {
      try { navigator.clipboard.writeText(txt); } catch (_) {}
      const t = document.getElementById("ldcToast");
      if (t) { t.textContent = okMsg; setTimeout(() => { if (t.textContent === okMsg) t.textContent = "Right-click drag draws arrows · Drag or click pieces"; }, 1800); }
    };
    g("ldcPgnBtn", () => copyTxt(game.toPGN(BOTS[Number(document.getElementById("chessDiffSel")?.value || 3)].name), "PGN copied to clipboard!"));
    g("ldcBanPgn", () => copyTxt(game.toPGN(BOTS[Number(document.getElementById("chessDiffSel")?.value || 3)].name), "PGN copied to clipboard!"));
    g("ldcFenBtn", () => copyTxt(game.toFEN(), "FEN copied to clipboard!"));
    const diffSel = document.getElementById("chessDiffSel");
    if (diffSel) diffSel.onchange = () => updateHud();
    modal.addEventListener("click", (e) => { if (e.target === modal) global.LumenChess.close(); });
    document.addEventListener("pointermove", onGlobalPointerMove);
    document.addEventListener("pointerup", onGlobalPointerUp);
  }

  function activeBoard() {
    if (viewPly === null) return game.board;
    if (viewPly === 0) {
      const b = Array.from({ length: 8 }, () => Array(8).fill(""));
      for (let c = 0; c < 8; c++) {
        b[0][c] = "b" + game.initBack[c]; b[1][c] = "bp";
        b[6][c] = "wp"; b[7][c] = "w" + game.initBack[c];
      }
      return b;
    }
    return game.history[Math.min(viewPly - 1, game.history.length - 1)].boardAfter;
  }

  function sqCenterPct(r, c) {
    const vr = flipped ? 7 - r : r, vc = flipped ? 7 - c : c;
    return [vc * 100 + 50, vr * 100 + 50];
  }

  function drawArrows() {
    const svg = document.getElementById("ldcArrows");
    if (!svg) return;
    let defs = `<defs>
      <marker id="ldcArrG" markerWidth="3.5" markerHeight="3.5" refX="2.5" refY="1.75" orient="auto"><polygon points="0 0, 3.5 1.75, 0 3.5" fill="rgba(255,170,0,0.86)"/></marker>
      <marker id="ldcArrY" markerWidth="3.5" markerHeight="3.5" refX="2.5" refY="1.75" orient="auto"><polygon points="0 0, 3.5 1.75, 0 3.5" fill="rgba(129,182,76,0.92)"/></marker>
    </defs>`;
    let body = "";
    const addArrow = (fr, fc, tr, tc, color, marker) => {
      const [x1, y1] = sqCenterPct(fr, fc), [x2, y2] = sqCenterPct(tr, tc);
      const dx = x2 - x1, dy = y2 - y1, len = Math.hypot(dx, dy) || 1;
      const ex = x2 - dx / len * 20, ey = y2 - dy / len * 20;
      const sx = x1 + dx / len * 14, sy = y1 + dy / len * 14;
      body += `<line x1="${sx}" y1="${sy}" x2="${ex}" y2="${ey}" stroke="${color}" stroke-width="14" stroke-linecap="round" marker-end="url(#${marker})"/>`;
    };
    for (const a of userArrows) addArrow(a.fr, a.fc, a.tr, a.tc, "rgba(255,170,0,0.82)", "ldcArrG");
    if (hintArrow && viewPly === null) addArrow(hintArrow[0], hintArrow[1], hintArrow[2], hintArrow[3], "rgba(129,182,76,0.9)", "ldcArrY");
    svg.innerHTML = defs + body;
  }

  function fmtClk(ms) {
    const s = Math.max(0, Math.floor(ms / 1000));
    const m = Math.floor(s / 60);
    return `${m}:${String(s % 60).padStart(2, "0")}`;
  }

  function startClock() {
    clearInterval(clockTimer);
    clockTimer = setInterval(() => {
      if (game.result) return;
      const modal = document.getElementById("chessModal");
      if (!modal || modal.style.display === "none") return;
      if (game.turn === "w") whiteMs -= 500; else blackMs -= 500;
      if (whiteMs <= 0) { game.result = { winner: "b", reason: "Flag fall (FIDE Art. 6.9)" }; playSfx("end"); }
      if (blackMs <= 0) { game.result = { winner: "w", reason: "Flag fall (FIDE Art. 6.9)" }; playSfx("end"); }
      updateHud();
    }, 500);
  }

  function classifyMove(bestCp, afterCpMover) {
    const loss = bestCp - afterCpMover;
    if (loss <= 12) return { sym: "★", label: "Best", color: "#81b64c" };
    if (loss <= 55) return { sym: "✓", label: "Good", color: "#5c9e31" };
    if (loss <= 125) return { sym: "?!", label: "Inaccuracy", color: "#e5b53a" };
    if (loss <= 260) return { sym: "?", label: "Mistake", color: "#e58f2a" };
    return { sym: "??", label: "Blunder", color: "#ca3431" };
  }

  function updateHud() {
    const lvl = Number(document.getElementById("chessDiffSel")?.value || 3);
    const bot = BOTS[lvl] || BOTS[3];
    const topIsWhite = flipped;
    const caps = game.getCaptured(activeBoard());
    const setPlate = (prefix, isWhite) => {
      const isBot = (isWhite ? "w" : "b") === aiSide;
      const av = document.getElementById(prefix + "Av");
      const nm = document.getElementById(prefix + "Name");
      const rt = document.getElementById(prefix + "Rat");
      const cp = document.getElementById(prefix + "Caps");
      const ck = document.getElementById(prefix + "Clk");
      if (av) { av.textContent = isBot ? bot.avatar : "Y"; av.style.background = isBot ? bot.color : "#1894f5"; }
      if (nm) nm.textContent = isBot ? bot.name : "You";
      if (rt) rt.textContent = isBot ? `(${bot.rating})` : `(${isWhite ? "White" : "Black"})`;
      if (cp) {
        const list = isWhite ? caps.byWhite : caps.byBlack;
        const adv = isWhite ? caps.diff : -caps.diff;
        cp.innerHTML = list.map((p) => pieceSvg(p)).join("") + (adv > 0 ? `<span class="ldc-mat">+${adv}</span>` : "");
      }
      if (ck) {
        const ms = isWhite ? whiteMs : blackMs;
        ck.textContent = fmtClk(ms);
        const active = !game.result && ((game.turn === "w") === isWhite);
        ck.className = `ldc-clock ${isWhite ? "w" : "b"}${active ? " act" : ""}${ms < 20000 ? " low" : ""}`;
      }
    };
    setPlate("ldcTop", topIsWhite);
    setPlate("ldcBot", !topIsWhite);

    const op = document.getElementById("ldcOpening");
    if (op) op.textContent = detectOpening(viewPly === null ? game.uciLog : game.uciLog.slice(0, viewPly));
    const vr = document.getElementById("ldcVariant");
    if (vr) vr.textContent = game.is960 ? "Chess960" : "FIDE E.I.01";

    const st = document.getElementById("ldcCoach");
    if (st) {
      if (game.result) {
        const txt = game.result.winner === "draw" ? `Draw — ${game.result.reason}` : `${game.result.winner === "w" ? "White" : "Black"} wins — ${game.result.reason}`;
        st.innerHTML = `<span class="ldc-qbadge" style="background:#81b64c">END</span><span id="chessStatus">${txt}</span>`;
      } else if (viewPly !== null) {
        st.innerHTML = `<span class="ldc-qbadge" style="background:#4f8cc9">VIEW</span><span id="chessStatus">Move ${viewPly}/${game.history.length} — click ▶| for live</span>`;
      } else {
        st.innerHTML = (coachBadge ? coachBadge : "") + `<span id="chessStatus">${coachNote}</span>`;
      }
    }

    const evWhite = document.getElementById("ldcEvalWhite");
    const evLbl = document.getElementById("ldcEvalLbl");
    if (evWhite && evLbl) {
      const whitePct = Math.abs(lastEvalWhiteCp) >= 25000 ? (lastEvalWhiteCp > 0 ? 100 : 0) : Math.max(4, Math.min(96, 50 + Math.tanh(lastEvalWhiteCp / 420) * 46));
      evWhite.className = "ldc-eval-white" + (flipped ? " flipped" : "");
      evWhite.style.height = `${whitePct.toFixed(1)}%`;
      const disp = fmtEval(lastEvalWhiteCp);
      evLbl.textContent = disp;
      const whiteTop = flipped;
      if ((lastEvalWhiteCp >= 0 && !whiteTop) || (lastEvalWhiteCp < 0 && whiteTop)) {
        evLbl.style.top = "auto"; evLbl.style.bottom = "3px"; evLbl.style.color = lastEvalWhiteCp >= 0 ? "#1f1e1b" : "#fff";
      } else {
        evLbl.style.bottom = "auto"; evLbl.style.top = "3px"; evLbl.style.color = lastEvalWhiteCp < 0 ? "#fff" : "#1f1e1b";
      }
    }

    const log = document.getElementById("chessMoves");
    if (log) {
      if (!game.sanLog.length) {
        log.innerHTML = `<div style="padding:14px;color:#8e8a82;text-align:center;font-size:11.5px;">No moves yet — drag or click a piece!</div>`;
      } else {
        log.innerHTML = "";
        for (let i = 0; i < game.sanLog.length; i += 2) {
          const row = document.createElement("div"); row.className = "ldc-mrow";
          const mn = document.createElement("span"); mn.className = "ldc-mnum"; mn.textContent = `${Math.floor(i / 2) + 1}.`;
          row.appendChild(mn);
          for (let k = 0; k < 2; k++) {
            const idx = i + k;
            const btn = document.createElement("button"); btn.type = "button";
            if (idx < game.sanLog.length) {
              const isCur = (viewPly === null && idx === game.sanLog.length - 1) || viewPly === idx + 1;
              btn.className = "ldc-mbtn" + (isCur ? " cur" : "");
              const q = game.qualities[idx];
              btn.innerHTML = game.sanLog[idx] + (q ? ` <span style="color:${q.color};font-size:10px">${q.sym}</span>` : "");
              btn.onclick = () => { viewPly = idx + 1 >= game.history.length ? null : idx + 1; renderBoard(); updateHud(); };
            } else { btn.style.visibility = "hidden"; }
            row.appendChild(btn);
          }
          log.appendChild(row);
        }
        if (viewPly === null) log.scrollTop = log.scrollHeight;
      }
    }

    const ban = document.getElementById("ldcBanner");
    if (ban) {
      if (game.result && viewPly === null) {
        ban.style.display = "flex";
        document.getElementById("ldcBanTitle").textContent = game.result.winner === "draw" ? "Draw!" : (game.result.winner === "w" ? "White Wins!" : "Black Wins!");
        document.getElementById("ldcBanSub").textContent = game.result.reason;
      } else ban.style.display = "none";
    }
  }

  function showPromoPicker(moves, r, c) {
    pendingPromo = { moves, r, c };
    const box = document.getElementById("ldcPromo");
    if (!box) return;
    const color = game.turn;
    box.innerHTML = "";
    for (const pr of ["q", "r", "b", "n"]) {
      const m = moves.find((x) => x.promo === pr);
      if (!m) continue;
      const b = document.createElement("button"); b.type = "button"; b.innerHTML = pieceSvg(color + pr);
      b.onclick = () => {
        pendingPromo = null; box.style.display = "none";
        executePlayerMove(m);
      };
      box.appendChild(b);
    }
    const vr = flipped ? 7 - r : r, vc = flipped ? 7 - c : c;
    box.style.left = `${Math.max(0, Math.min(86, vc * 12.5))}%`;
    box.style.top = vr === 0 ? "0%" : "auto";
    box.style.bottom = vr === 7 ? "0%" : "auto";
    box.style.display = "flex";
  }

  function executePlayerMove(chosen) {
    if (game.result || game.turn === aiSide || viewPly !== null) return;
    const preBest = game.bestMove(2);
    const bestCp = preBest ? (game.turn === "w" ? preBest.evalCp : -preBest.evalCp) : game.evaluate();
    const mv = game.makeMove(chosen);
    if (!mv) return;
    const afterCpMover = -game.evaluate();
    const q = classifyMove(bestCp, afterCpMover);
    game.qualities[game.history.length - 1] = q;
    coachBadge = `<span class="ldc-qbadge" style="background:${q.color}">${q.sym}</span>`;
    coachNote = `${mv.san} · ${q.label}${mv.check ? " — Check!" : ""}`;
    lastEvalWhiteCp = game.turn === "w" ? game.evaluate() : -game.evaluate();
    if (game.turn === "b") whiteMs += incMs; else blackMs += incMs;
    selected = null; hintArrow = null; userArrows = []; userHighlights.clear();
    if (mv.result) playSfx("end");
    else if (mv.check) playSfx("check");
    else if (mv.promo) playSfx("promo");
    else if (mv.castle) playSfx("castle");
    else if (mv.cap) playSfx("capture");
    else playSfx("move");
    renderBoard(); updateHud(); maybeAiMove();
  }

  function maybeAiMove() {
    if (game.result || game.turn !== aiSide) return;
    const lvl = Number(document.getElementById("chessDiffSel")?.value || 3);
    coachNote = `${BOTS[lvl].name} is thinking…`; coachBadge = ""; updateHud();
    setTimeout(() => {
      if (game.result || game.turn !== aiSide) return;
      const pick = game.bestMove(lvl);
      if (!pick) return;
      const mv = game.makeMove(pick.move);
      if (!mv) return;
      game.qualities[game.history.length - 1] = pick.book ? { sym: "BK", label: "Book", color: "#9c7a49" } : null;
      lastEvalWhiteCp = pick.evalCp;
      if (aiSide === "w") whiteMs += incMs; else blackMs += incMs;
      coachBadge = pick.book ? `<span class="ldc-qbadge" style="background:#9c7a49">BOOK</span>` : "";
      coachNote = `${BOTS[lvl].name} played ${mv.san}${mv.check ? " — Check!" : ""}`;
      if (mv.result) playSfx("end");
      else if (mv.check) playSfx("check");
      else if (mv.promo) playSfx("promo");
      else if (mv.castle) playSfx("castle");
      else if (mv.cap) playSfx("capture");
      else playSfx("move");
      renderBoard(); updateHud();
      if (typeof global.__ldOnChessMove === "function") {
        global.__ldOnChessMove({ side: aiSide, san: mv.san, fen: game.toFEN(), evalCp: pick.evalCp, book: !!pick.book, result: mv.result });
      }
    }, 140);
  }

  function squareFromPoint(clientX, clientY) {
    const grid = document.getElementById("chessBoard");
    if (!grid) return null;
    const r = grid.getBoundingClientRect();
    if (clientX < r.left || clientX > r.right || clientY < r.top || clientY > r.bottom) return null;
    const vc = Math.floor((clientX - r.left) / r.width * 8);
    const vr = Math.floor((clientY - r.top) / r.height * 8);
    return [flipped ? 7 - vr : vr, flipped ? 7 - vc : vc];
  }

  function onGlobalPointerMove(e) {
    if (!dragState) return;
    if (!dragState.active && Math.hypot(e.clientX - dragState.sx, e.clientY - dragState.sy) > 6) {
      dragState.active = true;
      dragState.ghost.style.display = "block";
    }
    if (dragState.active) {
      dragState.ghost.style.left = `${e.clientX}px`;
      dragState.ghost.style.top = `${e.clientY}px`;
    }
  }

  function onGlobalPointerUp(e) {
    if (!dragState) return;
    const ds = dragState;
    dragState = null;
    if (ds.ghost) ds.ghost.remove();
    if (ds.active) {
      const dst = squareFromPoint(e.clientX, e.clientY);
      if (dst && (dst[0] !== ds.fr || dst[1] !== ds.fc)) {
        const match = game.legalMoves(game.turn).filter((m) => m.fr === ds.fr && m.fc === ds.fc && m.tr === dst[0] && m.tc === dst[1]);
        if (match.length === 1) { executePlayerMove(match[0]); return; }
        if (match.length > 1) { showPromoPicker(match, dst[0], dst[1]); return; }
      }
      renderBoard();
    }
  }

  function renderBoard() {
    const grid = document.getElementById("chessBoard");
    if (!grid) return;
    grid.innerHTML = "";
    const th = THEMES[themeKey] || THEMES.green;
    const b = activeBoard();
    const legal = viewPly === null ? game.legalMoves(game.turn) : [];
    const hIdx = viewPly === null ? game.history.length - 1 : viewPly - 1;
    const lastH = hIdx >= 0 && game.history[hIdx] ? game.history[hIdx].lastMove : null;
    let kingInChk = null;
    if (viewPly === null && game.inCheck(game.turn)) kingInChk = game.findKing(game.turn);
    const targetMoves = selected && viewPly === null ? legal.filter((m) => m.fr === selected[0] && m.fc === selected[1]) : [];

    for (let vi = 0; vi < 8; vi++) {
      for (let vj = 0; vj < 8; vj++) {
        const r = flipped ? 7 - vi : vi;
        const c = flipped ? 7 - vj : vj;
        const cell = document.createElement("div");
        cell.className = "ldc-sq";
        const light = (r + c) % 2 === 0;
        let bg = light ? th.light : th.dark;
        if (lastH && ((lastH[0] === r && lastH[1] === c) || (lastH[2] === r && lastH[3] === c))) bg = light ? th.lastL : th.lastD;
        if (selected && selected[0] === r && selected[1] === c && viewPly === null) bg = th.sel;
        cell.style.background = kingInChk && kingInChk[0] === r && kingInChk[1] === c
          ? `radial-gradient(circle, #ff3b30 0%, #c81d25 55%, ${bg} 90%)`
          : bg;

        if (userHighlights.has(`${r},${c}`)) {
          const hl = document.createElement("div"); hl.className = "ldc-hl"; cell.appendChild(hl);
        }
        // Coordinates inside left file & bottom rank squares (Chess.com signature)
        const coordCol = light ? th.dark : th.light;
        if (vj === 0) { const cr = document.createElement("span"); cr.className = "ldc-coord rank"; cr.style.color = coordCol; cr.textContent = 8 - r; cell.appendChild(cr); }
        if (vi === 7) { const cf = document.createElement("span"); cf.className = "ldc-coord file"; cf.style.color = coordCol; cf.textContent = FILES[c]; cell.appendChild(cf); }

        const p = b[r][c];
        if (p) cell.insertAdjacentHTML("beforeend", pieceSvg(p));

        const tMove = targetMoves.find((m) => m.tr === r && m.tc === c);
        if (tMove) {
          const ind = document.createElement("span");
          ind.className = tMove.cap ? "ldc-ring" : "ldc-dot";
          cell.appendChild(ind);
        }

        cell.oncontextmenu = (e) => e.preventDefault();
        cell.onpointerdown = (e) => {
          if (e.button === 2) { rightDownSq = [r, c]; return; }
          if (e.button !== 0 || viewPly !== null || game.result || game.turn === aiSide) return;
          if (pendingPromo) { pendingPromo = null; document.getElementById("ldcPromo").style.display = "none"; }
          if (p && p[0] === game.turn && (!selected || !targetMoves.some((m) => m.tr === r && m.tc === c))) {
            selected = [r, c];
            const ghost = document.createElement("div"); ghost.className = "ldc-drag-ghost"; ghost.style.display = "none"; ghost.innerHTML = pieceSvg(p);
            document.body.appendChild(ghost);
            dragState = { fr: r, fc: c, sx: e.clientX, sy: e.clientY, ghost, active: false };
            renderBoard();
          }
        };
        cell.onpointerup = (e) => {
          if (e.button === 2 && rightDownSq) {
            const [sr, sc] = rightDownSq; rightDownSq = null;
            if (sr === r && sc === c) {
              const k = `${r},${c}`;
              if (userHighlights.has(k)) userHighlights.delete(k); else userHighlights.add(k);
              renderBoard();
            } else {
              const idx = userArrows.findIndex((a) => a.fr === sr && a.fc === sc && a.tr === r && a.tc === c);
              if (idx >= 0) userArrows.splice(idx, 1); else userArrows.push({ fr: sr, fc: sc, tr: r, tc: c });
              drawArrows();
            }
            return;
          }
        };
        cell.onclick = () => {
          if (viewPly !== null || game.result || game.turn === aiSide) return;
          userArrows = []; userHighlights.clear();
          if (selected) {
            const match = targetMoves.filter((m) => m.tr === r && m.tc === c);
            if (match.length === 1) { executePlayerMove(match[0]); return; }
            if (match.length > 1) { showPromoPicker(match, r, c); return; }
          }
          if (p && p[0] === game.turn) selected = [r, c];
          else selected = null;
          renderBoard(); drawArrows();
        };
        grid.appendChild(cell);
      }
    }
    drawArrows();
  }

  function newGame(is960 = false) {
    const tc = (document.getElementById("chessTcSel")?.value || "600,5").split(",");
    whiteMs = Number(tc[0]) * 1000; blackMs = Number(tc[0]) * 1000; incMs = Number(tc[1] || 0) * 1000;
    aiSide = document.getElementById("chessSideSel")?.value || "b";
    flipped = aiSide === "w";
    selected = null; viewPly = null; pendingPromo = null; hintArrow = null;
    userArrows = []; userHighlights.clear(); lastEvalWhiteCp = 0;
    coachBadge = ""; coachNote = "White to move — good luck!";
    const pbox = document.getElementById("ldcPromo"); if (pbox) pbox.style.display = "none";
    game.reset(is960);
    renderBoard(); updateHud(); startClock(); maybeAiMove();
  }

  global.LumenChess = {
    game,
    FIDE_LAWS_KNOWLEDGE,
    open() {
      buildUI();
      const m = document.getElementById("chessModal");
      if (!m) return;
      m.style.display = "flex";
      renderBoard(); updateHud(); startClock();
    },
    close() {
      const m = document.getElementById("chessModal");
      if (m) m.style.display = "none";
    },
    newGame,
    flip() { flipped = !flipped; renderBoard(); updateHud(); },
    undo() {
      game.undoMove();
      if (game.turn === aiSide) game.undoMove();
      selected = null; viewPly = null; hintArrow = null;
      lastEvalWhiteCp = game.turn === "w" ? game.evaluate() : -game.evaluate();
      coachBadge = ""; coachNote = "Move undone — your turn.";
      renderBoard(); updateHud();
    },
    hint() {
      const p = game.bestMove(3);
      if (!p) return null;
      hintArrow = [p.move.fr, p.move.fc, p.move.tr, p.move.tc];
      coachBadge = `<span class="ldc-qbadge" style="background:#81b64c">HINT</span>`;
      coachNote = `Best: ${game.formatSAN(p.move, game.legalMoves())} (${fmtEval(p.evalCp)})`;
      renderBoard(); updateHud();
      return p;
    },
    resign() {
      if (game.result) return;
      game.result = { winner: game.turn === "w" ? "b" : "w", reason: "Resignation (FIDE Art. 5.1.b)" };
      playSfx("end"); updateHud();
    },
    offerDraw() {
      if (game.result) return;
      if (Math.abs(game.evaluate()) <= 75 || game.halfmove >= 60) {
        game.result = { winner: "draw", reason: "Draw agreed (=) (FIDE Art. 9.1)" };
        playSfx("end");
      } else {
        coachBadge = `<span class="ldc-qbadge" style="background:#e58f2a">NO</span>`;
        coachNote = "AI declined draw (position imbalanced).";
      }
      updateHud();
    },
    playByVoice(moveStr) {
      const res = game.makeMove(moveStr);
      if (!res) return { ok: false, error: `Illegal move per FIDE Laws: ${moveStr}`, legalSample: game.legalMoves().slice(0, 8).map((m) => game.moveToUci(m)) };
      viewPly = null; hintArrow = null;
      lastEvalWhiteCp = game.turn === "w" ? game.evaluate() : -game.evaluate();
      playSfx(res.result ? "end" : res.check ? "check" : res.cap ? "capture" : "move");
      renderBoard(); updateHud(); maybeAiMove();
      return { ok: true, played: res.san, fen: game.toFEN(), result: res.result };
    },
    state() {
      return { ok: true, fen: game.toFEN(), opening: detectOpening(game.uciLog), turn: game.turn, inCheck: game.inCheck(game.turn), moves: game.sanLog, result: game.result, legalCount: game.legalMoves().length };
    },
  };
})(typeof window !== "undefined" ? window : globalThis);
