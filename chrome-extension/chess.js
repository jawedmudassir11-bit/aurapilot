// LumenDesk 7.0 — FIDE-Compliant Chess Engine + Master Alpha-Beta AI + Interactive Arena Menu
// Grounded directly in the Official FIDE Laws of Chess (E.I.01, Articles 1-14 & Appendices A-F).
// Strictly built-in Play-vs-AI & Coach Arena (never cheats on external multiplayer sites).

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

  const UNICODE = {
    wp: "♙", wn: "♘", wb: "♗", wr: "♖", wq: "♕", wk: "♔",
    bp: "♟", bn: "♞", bb: "♝", br: "♜", bq: "♛", bk: "♚",
  };

  const FILES = "abcdefgh";
  const MAT = { p: 100, n: 320, b: 330, r: 500, q: 900, k: 20000 };

  // Piece-square tables from White's perspective (rank 8 at index 0 -> rank 1 at index 7)
  const PST_P = [
    0,  0,  0,  0,  0,  0,  0,  0,
   50, 50, 50, 50, 50, 50, 50, 50,
   10, 10, 20, 30, 30, 20, 10, 10,
    5,  5, 10, 28, 28, 10,  5,  5,
    0,  0,  0, 24, 24,  0,  0,  0,
    5, -5,-10,  0,  0,-10, -5,  5,
    5, 10, 10,-20,-20, 10, 10,  5,
    0,  0,  0,  0,  0,  0,  0,  0
  ];
  const PST_N = [
   -50,-40,-30,-30,-30,-30,-40,-50,
   -40,-20,  0,  0,  0,  0,-20,-40,
   -30,  0, 12, 16, 16, 12,  0,-30,
   -30,  5, 16, 22, 22, 16,  5,-30,
   -30,  0, 16, 22, 22, 16,  0,-30,
   -30,  5, 12, 16, 16, 12,  5,-30,
   -40,-20,  0,  5,  5,  0,-20,-40,
   -50,-40,-30,-30,-30,-30,-40,-50
  ];
  const PST_B = [
   -20,-10,-10,-10,-10,-10,-10,-20,
   -10,  0,  0,  0,  0,  0,  0,-10,
   -10,  0,  6, 10, 10,  6,  0,-10,
   -10,  6,  6, 12, 12,  6,  6,-10,
   -10,  0, 12, 12, 12, 12,  0,-10,
   -10, 10, 10, 10, 10, 10, 10,-10,
   -10,  6,  0,  0,  0,  0,  6,-10,
   -20,-10,-10,-10,-10,-10,-10,-20
  ];
  const PST_R = [
    0,  0,  0,  0,  0,  0,  0,  0,
    6, 12, 12, 12, 12, 12, 12,  6,
   -5,  0,  0,  0,  0,  0,  0, -5,
   -5,  0,  0,  0,  0,  0,  0, -5,
   -5,  0,  0,  0,  0,  0,  0, -5,
   -5,  0,  0,  0,  0,  0,  0, -5,
   -5,  0,  0,  0,  0,  0,  0, -5,
    0,  0,  0,  6,  6,  0,  0,  0
  ];
  const PST_Q = [
   -20,-10,-10, -5, -5,-10,-10,-20,
   -10,  0,  0,  0,  0,  0,  0,-10,
   -10,  0,  5,  5,  5,  5,  0,-10,
    -5,  0,  5,  5,  5,  5,  0, -5,
     0,  0,  5,  5,  5,  5,  0, -5,
   -10,  5,  5,  5,  5,  5,  0,-10,
   -10,  0,  5,  0,  0,  0,  0,-10,
   -20,-10,-10, -5, -5,-10,-10,-20
  ];
  const PST_K_MG = [
   -30,-40,-40,-50,-50,-40,-40,-30,
   -30,-40,-40,-50,-50,-40,-40,-30,
   -30,-40,-40,-50,-50,-40,-40,-30,
   -30,-40,-40,-50,-50,-40,-40,-30,
   -20,-30,-30,-40,-40,-30,-30,-20,
   -10,-20,-20,-20,-20,-20,-20,-10,
    20, 20,  0,  0,  0,  0, 20, 20,
    20, 32, 10,  0,  0, 10, 32, 20
  ];
  const PST_K_EG = [
   -50,-40,-30,-20,-20,-30,-40,-50,
   -30,-20,-10,  0,  0,-10,-20,-30,
   -30,-10, 20, 30, 30, 20,-10,-30,
   -30,-10, 30, 40, 40, 30,-10,-30,
   -30,-10, 30, 40, 40, 30,-10,-30,
   -30,-10, 20, 30, 30, 20,-10,-30,
   -30,-30,  0,  0,  0,  0,-30,-30,
   -50,-30,-30,-30,-30,-30,-30,-50
  ];

  // Strong opening book keyed by UCI move prefix (standard chess)
  const OPENING_BOOK = {
    "": ["e2e4", "d2d4", "c2c4", "g1f3"],
    "e2e4": ["c7c5", "e7e5", "e7e6", "c7c6"],
    "d2d4": ["d7d5", "g8f6", "e7e6"],
    "c2c4": ["e7e5", "g8f6", "c7c5"],
    "g1f3": ["d7d5", "g8f6"],
    "e2e4 e7e5": ["g1f3"],
    "e2e4 e7e5 g1f3": ["b8c6", "g8f6"],
    "e2e4 e7e5 g1f3 b8c6": ["f1b5", "f1c4", "d2d4"],
    "e2e4 e7e5 g1f3 b8c6 f1c4": ["f8c5", "g8f6"],
    "e2e4 e7e5 g1f3 b8c6 f1b5": ["a7a6", "g8f6"],
    "e2e4 c7c5": ["g1f3"],
    "e2e4 c7c5 g1f3": ["d7d6", "b8c6", "e7e6"],
    "e2e4 c7c5 g1f3 d7d6": ["d2d4"],
    "d2d4 d7d5": ["c2c4", "g1f3"],
    "d2d4 d7d5 c2c4": ["e7e6", "c7c6", "d5c4"],
    "d2d4 g8f6": ["c2c4", "g1f3"],
    "d2d4 g8f6 c2c4": ["e7e6", "g7g6"],
    "e2e4 e7e6": ["d2d4"],
    "e2e4 e7e6 d2d4": ["d7d5"],
    "e2e4 c7c6": ["d2d4"],
    "e2e4 c7c6 d2d4": ["d7d5"],
  };

  function sqName(r, c) { return FILES[c] + (8 - r); }
  function parseSq(s) {
    if (!s || s.length !== 2) return null;
    const c = FILES.indexOf(s[0]);
    const r = 8 - Number(s[1]);
    return (c >= 0 && c < 8 && r >= 0 && r < 8) ? [r, c] : null;
  }

  class FideChess {
    constructor(is960 = false) {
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
      this.turn = "w";
      this.castling = { wK: true, wQ: true, bK: true, bQ: true };
      this.initKingCol = back.indexOf("k");
      const rCols = back.map((p, i) => p === "r" ? i : -1).filter((i) => i >= 0);
      this.initRookQ = rCols[0];
      this.initRookK = rCols[1];
      this.ep = null; // [r, c] target square skipped by 2-square pawn push
      this.halfmove = 0;
      this.fullmove = 1;
      this.history = [];
      this.sanLog = [];
      this.uciLog = [];
      this.posCounts = {};
      this.result = null; // { winner: 'w'|'b'|'draw', reason: '...' }
      this.recordPosition();
    }

    static generate960Rank() {
      // Official FIDE Appendix F: opposite-colored bishops, king between rooks!
      const arr = Array(8).fill("");
      const dark = [0, 2, 4, 6];
      const light = [1, 3, 5, 7];
      arr[dark[Math.floor(Math.random() * 4)]] = "b";
      arr[light[Math.floor(Math.random() * 4)]] = "b";
      const empty = () => arr.map((v, i) => v ? -1 : i).filter((i) => i >= 0);
      let e = empty(); arr[e[Math.floor(Math.random() * e.length)]] = "q";
      e = empty(); arr[e[Math.floor(Math.random() * e.length)]] = "n";
      e = empty(); arr[e[Math.floor(Math.random() * e.length)]] = "n";
      e = empty().sort((a, b) => a - b);
      arr[e[0]] = "r"; arr[e[1]] = "k"; arr[e[2]] = "r";
      return arr;
    }

    posKey() {
      // FIDE Article 9.2 exact identity: board + side + castling + en passant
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
      // Pawns
      const pr = byColor === "w" ? r + 1 : r - 1;
      if (pr >= 0 && pr < 8) {
        if (c > 0 && this.board[pr][c - 1] === byColor + "p") return true;
        if (c < 7 && this.board[pr][c + 1] === byColor + "p") return true;
      }
      // Knights
      for (const [dr, dc] of [[-2,-1],[-2,1],[-1,-2],[-1,2],[1,-2],[1,2],[2,-1],[2,1]]) {
        const nr = r + dr, nc = c + dc;
        if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8 && this.board[nr][nc] === byColor + "n") return true;
      }
      // King
      for (let dr = -1; dr <= 1; dr++) for (let dc = -1; dc <= 1; dc++) {
        if (!dr && !dc) continue;
        const nr = r + dr, nc = c + dc;
        if (nr >= 0 && nr < 8 && nc >= 0 && nc < 8 && this.board[nr][nc] === byColor + "k") return true;
      }
      // Bishops / Queens
      for (const [dr, dc] of [[-1,-1],[-1,1],[1,-1],[1,1]]) {
        let nr = r + dr, nc = c + dc;
        while (nr >= 0 && nr < 8 && nc >= 0 && nc < 8) {
          const p = this.board[nr][nc];
          if (p) { if (p === byColor + "b" || p === byColor + "q") return true; break; }
          nr += dr; nc += dc;
        }
      }
      // Rooks / Queens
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
      if (!k) return false;
      return this.isAttacked(k[0], k[1], color === "w" ? "b" : "w");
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
            // Castling (Standard & Chess960 — FIDE Art. 3.8.b + Appendix F!)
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
                for (let x = lo; x <= hi; x++) {
                  if (x !== c && x !== rookCol && this.board[backR][x]) { clear = false; break; }
                }
                if (!clear) continue;
                const kLo = Math.min(c, kDest), kHi = Math.max(c, kDest);
                let safe = true;
                for (let x = kLo; x <= kHi; x++) {
                  if (this.isAttacked(backR, x, opp)) { safe = false; break; }
                }
                if (safe) moves.push({ fr: backR, fc: c, tr: backR, tc: kDest, castle: side, rookFrom: rookCol, rookTo: rDest });
              }
            }
          }
        }
      }
      return moves;
    }

    applyRaw(m) {
      const undo = {
        snap: this.snapshot(),
        captured: this.board[m.tr][m.tc],
      };
      const piece = this.board[m.fr][m.fc];
      const color = piece[0];
      this.board[m.fr][m.fc] = "";
      if (m.castle) {
        this.board[m.fr][m.rookFrom] = "";
        this.board[m.tr][m.tc] = color + "k";
        this.board[m.tr][m.rookTo] = color + "r";
      } else {
        if (m.ep) {
          undo.epCap = this.board[m.fr][m.tc];
          this.board[m.fr][m.tc] = "";
        }
        this.board[m.tr][m.tc] = m.promo ? color + m.promo : piece;
      }
      // Update castling rights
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
      this.board = s.board;
      this.turn = s.turn;
      this.castling = s.castling;
      this.ep = s.ep;
      this.halfmove = s.halfmove;
      this.fullmove = s.fullmove;
      this.result = s.result;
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
      // FIDE Article 5.2.b / 9.6 basic dead positions
      const pieces = [];
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
        const p = this.board[r][c];
        if (p && p[1] !== "k") pieces.push({ p, r, c });
      }
      if (pieces.length === 0) return true; // K vs K
      if (pieces.length === 1 && (pieces[0].p[1] === "b" || pieces[0].p[1] === "n")) return true; // K+B/N vs K
      if (pieces.length === 2 && pieces[0].p[1] === "b" && pieces[1].p[1] === "b" && pieces[0].p[0] !== pieces[1].p[0]) {
        return ((pieces[0].r + pieces[0].c) % 2) === ((pieces[1].r + pieces[1].c) % 2);
      }
      return false;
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
        if (this.isDeadPosition()) this.result = { winner: "draw", reason: "Dead position / Insufficient material (FIDE Art. 5.2.b)" };
        else if (this.halfmove >= 100) this.result = { winner: "draw", reason: "50-move rule (FIDE Art. 9.3)" };
      }
      const san = sanBase + suffix;
      this.recordPosition();
      if (!this.result && this.posCounts[this.posKey()] >= 3) {
        this.result = { winner: "draw", reason: "Threefold repetition (FIDE Art. 9.2)" };
      }
      this.history.push({ undo, uci, san, key: this.posKey(), lastMove: [m.fr, m.fc, m.tr, m.tc] });
      this.sanLog.push(san);
      this.uciLog.push(uci);
      return { san, uci, result: this.result, check };
    }

    undoMove() {
      const h = this.history.pop();
      if (!h) return false;
      this.posCounts[h.key] = Math.max(0, (this.posCounts[h.key] || 1) - 1);
      this.revertRaw(h.undo);
      this.sanLog.pop();
      this.uciLog.pop();
      return true;
    }

    moveToUci(m) {
      return sqName(m.fr, m.fc) + sqName(m.tr, m.tc) + (m.promo || "");
    }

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

    evaluate() {
      let score = 0;
      let nonPawn = 0;
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
        const p = this.board[r][c];
        if (!p) continue;
        if (p[1] !== "p" && p[1] !== "k") nonPawn++;
      }
      const endgame = nonPawn <= 6;
      for (let r = 0; r < 8; r++) for (let c = 0; c < 8; c++) {
        const p = this.board[r][c];
        if (!p) continue;
        const w = p[0] === "w";
        const t = p[1];
        const idx = w ? r * 8 + c : (7 - r) * 8 + c;
        let pst = 0;
        if (t === "p") pst = PST_P[idx];
        else if (t === "n") pst = PST_N[idx];
        else if (t === "b") pst = PST_B[idx];
        else if (t === "r") pst = PST_R[idx];
        else if (t === "q") pst = PST_Q[idx];
        else if (t === "k") pst = endgame ? PST_K_EG[idx] : PST_K_MG[idx];
        const v = MAT[t] + pst;
        score += w ? v : -v;
      }
      return this.turn === "w" ? score : -score;
    }

    scoreMoveOrder(m) {
      let s = 0;
      if (m.cap) {
        const victim = this.board[m.tr][m.tc] ? MAT[this.board[m.tr][m.tc][1]] : 100;
        const attacker = MAT[this.board[m.fr][m.fc][1]];
        s += 1000 + victim * 10 - attacker;
      }
      if (m.promo) s += 900 + MAT[m.promo];
      if (m.castle) s += 120;
      return s;
    }

    quiescence(alpha, beta, qDepth) {
      const stand = this.evaluate();
      if (stand >= beta) return beta;
      if (stand > alpha) alpha = stand;
      if (qDepth <= 0) return stand;
      const caps = this.legalMoves(this.turn).filter((m) => m.cap || m.promo);
      caps.sort((a, b) => this.scoreMoveOrder(b) - this.scoreMoveOrder(a));
      for (const m of caps) {
        const u = this.applyRaw(m);
        const sc = -this.quiescence(-beta, -alpha, qDepth - 1);
        this.revertRaw(u);
        if (sc >= beta) return beta;
        if (sc > alpha) alpha = sc;
      }
      return alpha;
    }

    negamax(depth, alpha, beta, ply) {
      const moves = this.legalMoves(this.turn);
      if (moves.length === 0) {
        return this.inCheck(this.turn) ? -29000 + ply : 0;
      }
      if (this.halfmove >= 100 || this.isDeadPosition()) return 0;
      if (depth <= 0) return this.quiescence(alpha, beta, 3);
      moves.sort((a, b) => this.scoreMoveOrder(b) - this.scoreMoveOrder(a));
      let best = -Infinity;
      for (const m of moves) {
        const u = this.applyRaw(m);
        const sc = -this.negamax(depth - 1, -beta, -alpha, ply + 1);
        this.revertRaw(u);
        if (sc > best) best = sc;
        if (sc > alpha) alpha = sc;
        if (alpha >= beta) break;
      }
      return best;
    }

    bestMove(level = 3) {
      const legal = this.legalMoves(this.turn);
      if (!legal.length) return null;
      // Opening book (standard chess only)
      if (!this.is960 && level >= 2) {
        const key = this.uciLog.join(" ");
        const book = OPENING_BOOK[key];
        if (book && book.length) {
          const valid = book.map((u) => legal.find((m) => this.moveToUci(m) === u)).filter(Boolean);
          if (valid.length) return { move: valid[Math.floor(Math.random() * valid.length)], evalCp: 0, book: true };
        }
      }
      const depth = Math.max(1, Math.min(4, Number(level) || 3));
      legal.sort((a, b) => this.scoreMoveOrder(b) - this.scoreMoveOrder(a));
      let bestM = legal[0];
      let bestScore = -Infinity;
      let alpha = -Infinity;
      const beta = Infinity;
      for (const m of legal) {
        const u = this.applyRaw(m);
        const sc = -this.negamax(depth - 1, -beta, -alpha, 1);
        this.revertRaw(u);
        const jitter = depth === 1 ? (Math.random() - 0.5) * 90 : 0;
        if (sc + jitter > bestScore) { bestScore = sc + jitter; bestM = m; }
        if (sc > alpha) alpha = sc;
      }
      return { move: bestM, evalCp: Math.round(this.turn === "w" ? bestScore : -bestScore), depth };
    }
  }

  // ---- Interactive Liquid Glass Chess Arena Controller ----
  const game = new FideChess(false);
  let selected = null;
  let flipped = false;
  let aiSide = "b";
  let whiteMs = 600_000, blackMs = 600_000, incMs = 5_000;
  let clockTimer = null;

  function fmtClk(ms) {
    const s = Math.max(0, Math.floor(ms / 1000));
    const m = Math.floor(s / 60);
    return `${String(m).padStart(2, "0")}:${String(s % 60).padStart(2, "0")}`;
  }

  function startClock() {
    clearInterval(clockTimer);
    clockTimer = setInterval(() => {
      if (game.result) return;
      const modal = document.getElementById("chessModal");
      if (!modal || modal.style.display === "none") return;
      if (game.turn === "w") whiteMs -= 500; else blackMs -= 500;
      if (whiteMs <= 0) game.result = { winner: "b", reason: "Flag fall (FIDE Art. 6.9)" };
      if (blackMs <= 0) game.result = { winner: "w", reason: "Flag fall (FIDE Art. 6.9)" };
      updateChessHud();
    }, 500);
  }

  function updateChessHud(lastEvalCp = null) {
    const st = document.getElementById("chessStatus");
    const wk = document.getElementById("chessClkW");
    const bk = document.getElementById("chessClkB");
    const log = document.getElementById("chessMoves");
    const bar = document.getElementById("chessEvalFill");
    if (wk) wk.textContent = `♔ ${fmtClk(whiteMs)}`;
    if (bk) bk.textContent = `♚ ${fmtClk(blackMs)}`;
    if (st) {
      if (game.result) st.textContent = game.result.winner === "draw" ? `Draw — ${game.result.reason}` : `${game.result.winner === "w" ? "White" : "Black"} wins — ${game.result.reason}`;
      else st.textContent = `${game.turn === "w" ? "White" : "Black"} to move${game.inCheck(game.turn) ? " · CHECK!" : ""}${game.is960 ? " · Chess960" : ""}`;
    }
    if (log) {
      const pairs = [];
      for (let i = 0; i < game.sanLog.length; i += 2) {
        pairs.push(`${Math.floor(i / 2) + 1}. ${game.sanLog[i]}${game.sanLog[i + 1] ? " " + game.sanLog[i + 1] : ""}`);
      }
      log.textContent = pairs.join("  ") || "No moves yet — tap a piece to start!";
    }
    if (bar && lastEvalCp !== null) {
      const pct = Math.max(5, Math.min(95, 50 + Math.tanh(lastEvalCp / 450) * 45));
      bar.style.width = `${pct.toFixed(1)}%`;
    }
  }

  function maybeAiMove() {
    if (game.result || game.turn !== aiSide) return;
    const lvl = Number(document.getElementById("chessDiffSel")?.value || 3);
    setTimeout(() => {
      if (game.result || game.turn !== aiSide) return;
      const pick = game.bestMove(lvl);
      if (!pick) return;
      const mv = game.makeMove(pick.move);
      if (aiSide === "w") whiteMs += incMs; else blackMs += incMs;
      renderBoard();
      updateChessHud(pick.evalCp);
      if (typeof global.__ldOnChessMove === "function" && mv) {
        global.__ldOnChessMove({ side: aiSide, san: mv.san, fen: game.toFEN(), evalCp: pick.evalCp, book: !!pick.book, result: mv.result });
      }
    }, 120);
  }

  function renderBoard() {
    const grid = document.getElementById("chessBoard");
    if (!grid) return;
    grid.innerHTML = "";
    const legal = game.legalMoves(game.turn);
    const lastH = game.history[game.history.length - 1]?.lastMove || null;
    const kingInChk = game.inCheck(game.turn) ? game.findKing(game.turn) : null;
    const targetMoves = selected ? legal.filter((m) => m.fr === selected[0] && m.fc === selected[1]) : [];

    for (let vi = 0; vi < 8; vi++) {
      for (let vj = 0; vj < 8; vj++) {
        const r = flipped ? 7 - vi : vi;
        const c = flipped ? 7 - vj : vj;
        const cell = document.createElement("button");
        cell.type = "button";
        const light = (r + c) % 2 === 0;
        let bg = light ? "#dce8f5" : "#4f6f92";
        if (lastH && ((lastH[0] === r && lastH[1] === c) || (lastH[2] === r && lastH[3] === c))) bg = light ? "#9fd8f5" : "#2d8ac4";
        if (selected && selected[0] === r && selected[1] === c) bg = "#21d8f7";
        if (kingInChk && kingInChk[0] === r && kingInChk[1] === c) bg = "#d9384e";
        cell.style.cssText = `width:100%;aspect-ratio:1/1;border:none;padding:0;font-size:clamp(22px,4.2vw,34px);line-height:1;display:flex;align-items:center;justify-content:center;cursor:pointer;position:relative;background:${bg};color:${(game.board[r][c] || "")[0] === "w" ? "#ffffff" : "#0b1220"};text-shadow:${(game.board[r][c] || "")[0] === "w" ? "0 1px 3px rgba(0,0,0,0.8)" : "0 1px 1px rgba(255,255,255,0.25)"};`;
        const p = game.board[r][c];
        cell.textContent = p ? UNICODE[p] : "";
        if (targetMoves.some((m) => m.tr === r && m.tc === c)) {
          const dot = document.createElement("span");
          dot.style.cssText = "position:absolute;width:32%;height:32%;border-radius:999px;background:rgba(12,24,42,0.42);pointer-events:none;";
          cell.appendChild(dot);
        }
        cell.onclick = () => {
          if (game.result || game.turn === aiSide) return;
          if (selected) {
            const match = targetMoves.filter((m) => m.tr === r && m.tc === c);
            if (match.length) {
              let chosen = match[0];
              if (match.length > 1) {
                const pr = (window.prompt("Promote pawn to (q, r, b, n):", "q") || "q").toLowerCase();
                chosen = match.find((x) => x.promo === pr) || match[0];
              }
              const mv = game.makeMove(chosen);
              if (mv) {
                if (chosen && game.turn === "b") whiteMs += incMs; else blackMs += incMs;
                selected = null;
                renderBoard();
                updateChessHud();
                maybeAiMove();
                return;
              }
            }
          }
          if (p && p[0] === game.turn) selected = [r, c];
          else selected = null;
          renderBoard();
        };
        grid.appendChild(cell);
      }
    }
  }

  function newGame(is960 = false) {
    const tc = (document.getElementById("chessTcSel")?.value || "600,5").split(",");
    whiteMs = Number(tc[0]) * 1000;
    blackMs = Number(tc[0]) * 1000;
    incMs = Number(tc[1] || 0) * 1000;
    aiSide = document.getElementById("chessSideSel")?.value || "b";
    selected = null;
    game.reset(is960);
    renderBoard();
    updateChessHud(0);
    startClock();
    maybeAiMove();
  }

  global.LumenChess = {
    game,
    FIDE_LAWS_KNOWLEDGE,
    open() {
      const m = document.getElementById("chessModal");
      if (!m) return;
      m.style.display = "flex";
      renderBoard();
      updateChessHud(0);
      startClock();
    },
    close() {
      const m = document.getElementById("chessModal");
      if (m) m.style.display = "none";
    },
    newGame,
    flip() { flipped = !flipped; renderBoard(); },
    undo() { game.undoMove(); if (game.turn === aiSide) game.undoMove(); selected = null; renderBoard(); updateChessHud(); },
    hint() {
      const p = game.bestMove(3);
      if (!p) return null;
      const st = document.getElementById("chessStatus");
      if (st) st.textContent = `Hint: ${game.formatSAN(p.move, game.legalMoves())} (eval ${p.evalCp >= 0 ? "+" : ""}${(p.evalCp / 100).toFixed(2)})`;
      return p;
    },
    resign() {
      game.result = { winner: game.turn === "w" ? "b" : "w", reason: "Resignation (FIDE Art. 5.1.b)" };
      updateChessHud();
    },
    offerDraw() {
      const ev = game.evaluate();
      if (Math.abs(ev) <= 75 || game.halfmove >= 60) {
        game.result = { winner: "draw", reason: "Draw agreed (=) (FIDE Art. 9.1)" };
      } else {
        const st = document.getElementById("chessStatus");
        if (st) st.textContent = "AI declined draw offer (position is imbalanced).";
      }
      updateChessHud();
    },
    playByVoice(moveStr) {
      const res = game.makeMove(moveStr);
      if (!res) return { ok: false, error: `Illegal move per FIDE Laws: ${moveStr}`, legalSample: game.legalMoves().slice(0, 8).map((m) => game.moveToUci(m)) };
      renderBoard(); updateChessHud();
      maybeAiMove();
      return { ok: true, played: res.san, fen: game.toFEN(), result: res.result };
    },
    state() {
      return { ok: true, fen: game.toFEN(), turn: game.turn, inCheck: game.inCheck(game.turn), moves: game.sanLog, result: game.result, legalCount: game.legalMoves().length };
    },
  };
})(typeof window !== "undefined" ? window : globalThis);
