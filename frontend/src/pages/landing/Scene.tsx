/** Hero illustration: a kitchen on the left (flames, a wok with tossing food, steam), the bill on the right (a POS screen that fills in, a receipt, a UPI tick),
 *  and a delighted customer. Pure SVG + CSS keyframes: no libraries, no WebGL. Each loop runs on its own timing; with reduced motion everything stands still and
 *  the drawing is still complete. Decorative, so hidden from screen readers. */
export default function Scene() {
  return (
    <svg className="scene-art" viewBox="0 0 640 440" aria-hidden="true" focusable="false">
      <defs>
        <linearGradient id="sc-flame" x1="0" y1="1" x2="0" y2="0"><stop offset="0" stopColor="#ff5a1f" /><stop offset="1" stopColor="#ffd25a" /></linearGradient>
        <linearGradient id="sc-screen" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="#1d1d3d" /><stop offset="1" stopColor="#12122a" /></linearGradient>
        <radialGradient id="sc-glow" cx=".5" cy=".5" r=".5"><stop offset="0" stopColor="#ff9a4d" stopOpacity=".55" /><stop offset="1" stopColor="#ff9a4d" stopOpacity="0" /></radialGradient>
      </defs>

      {/* warm glow behind the stove */}
      <circle className="sc-glow" cx="150" cy="300" r="150" fill="url(#sc-glow)" />

      {/* chef */}
      <g className="sc-chef">
        <path d="M92 118c-18-4-26-30-8-40 4-16 24-20 34-9 8-12 30-10 34 6 18 2 24 26 8 36z" fill="#fff" />
        <rect x="96" y="112" width="60" height="14" rx="4" fill="#f1f1fb" />
        <circle cx="126" cy="150" r="30" fill="#ffd2a8" />
        <g className="sc-blink"><circle cx="115" cy="146" r="3.2" fill="#2a1b12" /><circle cx="137" cy="146" r="3.2" fill="#2a1b12" /></g>
        <path d="M113 158q13 13 26 0" fill="none" stroke="#2a1b12" strokeWidth="3" strokeLinecap="round" />
        <circle cx="108" cy="156" r="5" fill="#ff9d8a" opacity=".6" /><circle cx="144" cy="156" r="5" fill="#ff9d8a" opacity=".6" />
        <path d="M96 184h60l10 40H86z" fill="#fff" />
      </g>

      {/* stove */}
      <rect x="40" y="318" width="236" height="74" rx="14" fill="#262647" />
      <rect x="40" y="318" width="236" height="12" rx="6" fill="#34345e" />
      <circle cx="82" cy="360" r="8" fill="#3d3d6e" /><circle cx="116" cy="360" r="8" fill="#3d3d6e" />
      <g className="sc-flames">
        <path className="sc-f f1" d="M100 316c-9-10-6-22 0-30 2 8 10 12 10 20 0 4-3 8-10 10z" fill="url(#sc-flame)" />
        <path className="sc-f f2" d="M140 316c-11-12-7-26 0-36 3 10 12 14 12 24 0 6-4 10-12 12z" fill="url(#sc-flame)" />
        <path className="sc-f f3" d="M180 316c-9-10-6-22 0-30 2 8 10 12 10 20 0 4-3 8-10 10z" fill="url(#sc-flame)" />
      </g>

      {/* wok + tossing food */}
      <g className="sc-wok">
        <path d="M70 262h140c0 30-30 40-70 40s-70-10-70-40z" fill="#3a3a4a" />
        <path d="M70 262h140" stroke="#5b5b72" strokeWidth="5" strokeLinecap="round" />
        <rect x="206" y="256" width="64" height="9" rx="4.5" fill="#6b4a2b" />
        <g>
          <circle className="sc-food a" cx="110" cy="252" r="9" fill="#ff7a3d" />
          <circle className="sc-food b" cx="140" cy="252" r="8" fill="#5ccf6a" />
          <rect className="sc-food c" x="160" y="244" width="15" height="15" rx="4" fill="#ffd25a" />
          <circle className="sc-food d" cx="128" cy="252" r="6" fill="#ff4d6d" />
        </g>
      </g>

      {/* steam */}
      <g className="sc-steam" fill="none" stroke="#fff" strokeLinecap="round" strokeWidth="5">
        <path className="s1" d="M96 222c-9-12 9-18 0-30" /><path className="s2" d="M140 218c-9-12 9-18 0-30" /><path className="s3" d="M184 222c-9-12 9-18 0-30" />
      </g>

      {/* customer */}
      <g className="sc-guest">
        <circle cx="560" cy="86" r="34" fill="#ffd9b3" />
        <path d="M526 80c4-24 20-34 38-32 16 2 28 14 30 32-14-10-44-12-68 0z" fill="#3a2418" />
        <g className="sc-blink"><path d="M546 88q5-6 10 0M566 88q5-6 10 0" fill="none" stroke="#2a1b12" strokeWidth="3" strokeLinecap="round" /></g>
        <path d="M546 100q15 18 30 0z" fill="#fff" stroke="#2a1b12" strokeWidth="3" strokeLinejoin="round" />
        <circle cx="542" cy="100" r="6" fill="#ff9d8a" opacity=".6" /><circle cx="580" cy="100" r="6" fill="#ff9d8a" opacity=".6" />
        <path className="sc-heart" d="M606 40c-6-10-20-2-10 8l10 9 10-9c10-10-4-18-10-8z" fill="#ff4d6d" />
      </g>
      <g className="sc-stars" fill="#f5b942">
        {[0, 1, 2, 3, 4].map((i) => <g key={i} transform={`translate(${484 + i * 26} 148)`}><path className={'star st' + i} d="M0-9l2.6 6.2 6.7.5-5.1 4.4 1.6 6.5L0 4.5-5.8 8.6l1.6-6.5-5.1-4.4 6.7-.5z" /></g>)}
      </g>
      <g className="sc-bubble"><rect x="402" y="40" width="108" height="38" rx="19" fill="#fff" /><path d="M500 76l14 14-2-16z" fill="#fff" /><text x="456" y="65" textAnchor="middle" fontSize="17" fontWeight="700" fill="#2a1b52">Delicious!</text></g>

      {/* POS + bill */}
      <g className="sc-pos">
        <rect x="340" y="196" width="250" height="196" rx="18" fill="#262647" />
        <rect x="352" y="208" width="226" height="172" rx="10" fill="url(#sc-screen)" />
        <text x="365" y="232" fontSize="13" fontWeight="700" fill="#b4b4d0">TABLE 4 · BILL</text>
        <g className="sc-lines">
          <rect className="ln l1" x="365" y="246" width="120" height="9" rx="4.5" fill="#7c5cff" /><rect className="ln l1" x="520" y="246" width="44" height="9" rx="4.5" fill="#b4b4d0" />
          <rect className="ln l2" x="365" y="266" width="96" height="9" rx="4.5" fill="#7c5cff" /><rect className="ln l2" x="520" y="266" width="44" height="9" rx="4.5" fill="#b4b4d0" />
          <rect className="ln l3" x="365" y="286" width="136" height="9" rx="4.5" fill="#7c5cff" /><rect className="ln l3" x="520" y="286" width="44" height="9" rx="4.5" fill="#b4b4d0" />
          <rect className="ln l4" x="365" y="306" width="70" height="9" rx="4.5" fill="#ff7a45" /><rect className="ln l4" x="520" y="306" width="44" height="9" rx="4.5" fill="#ff7a45" />
        </g>
        <rect x="365" y="324" width="199" height="40" rx="10" fill="#f5b942" />
        <text x="378" y="350" fontSize="15" fontWeight="800" fill="#3a2600">TOTAL</text>
        <text x="552" y="351" textAnchor="end" fontSize="20" fontWeight="800" fill="#3a2600">₹ 1,260</text>
        <g className="sc-paid"><circle cx="540" cy="226" r="14" fill="#2fbf71" /><path d="M533 226l5 5 9-10" fill="none" stroke="#fff" strokeWidth="3.4" strokeLinecap="round" strokeLinejoin="round" /></g>
      </g>
      <g className="sc-receipt">
        <path d="M296 330h52v66l-6.5-5-6.5 5-6.5-5-6.5 5-6.5-5-6.5 5-6.5-5z" fill="#fff" />
        <rect x="304" y="340" width="36" height="4" rx="2" fill="#c9c9e0" /><rect x="304" y="350" width="28" height="4" rx="2" fill="#c9c9e0" /><rect x="304" y="360" width="34" height="4" rx="2" fill="#c9c9e0" />
      </g>
      <g className="sc-coins" fill="#f5b942">
        <circle className="co c1" cx="410" cy="190" r="9" /><circle className="co c2" cx="440" cy="190" r="8" /><circle className="co c3" cx="468" cy="190" r="10" />
      </g>
      <g className="sc-qr"><rect x="340" y="126" width="60" height="60" rx="10" fill="#fff" />
        {[0, 1, 2, 3, 4].flatMap((r) => [0, 1, 2, 3, 4].map((c) => ((r * 5 + c * 3 + r * c) % 3 === 0 ? <rect key={r + '-' + c} x={349 + c * 9} y={135 + r * 9} width="7" height="7" rx="1.5" fill="#1d1d3d" /> : null)))}
      </g>
    </svg>)
}
