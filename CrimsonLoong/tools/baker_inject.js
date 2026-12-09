// Offline Ultra-HD Asset Baker injected into the original Crimson Loong WebGL2 page.
// Exports 1:1 sculpted SDF dragon meshes, Chinese temple architecture, VR-tuned Zhangjiajie
// karst spires & cliffs, instanced maple/pine flora, 4K volumetric cloud skies + IBL maps,
// 2K PBR scale/head/rock/arch/flora/water maps, exact dragon rail tables, and the 90s stereo score.
(async () => {
  const post = async (url, body, ct = 'application/octet-stream') => {
    const r = await fetch(url, { method: 'POST', headers: { 'Content-Type': ct }, body });
    if (!r.ok) throw new Error(`POST ${url} failed: ${r.status}`);
  };
  const log = async (msg) => {
    console.log('[BAKER]', msg);
    await post('/log', String(msg), 'text/plain');
  };
  const saveBin = (rel, buf) => post('/save/' + rel, buf, 'application/octet-stream');
  const saveJson = (rel, obj) => post('/save/' + rel, JSON.stringify(obj), 'application/json');
  const saveCanvasPng = async (rel, cv) => {
    const blob = await new Promise((res) => cv.toBlob(res, 'image/png'));
    await saveBin(rel, await blob.arrayBuffer());
  };

  // Wait for original scene to finish building
  while (!window.__READY) await new Promise((r) => setTimeout(r, 100));
  if (window.__ERR || window.__UNSUPPORTED) {
    await post('/done', 'ERR: ' + (window.__ERR || window.__UNSUPPORTED), 'text/plain');
    return;
  }

  try {
    const { G, scene, R, Sky, frame } = window.__dbg;
    const M = window.__MODS;
    await log('Scene ready! Starting Ultra-HD Crimson Loong asset bake...');

    // ---- Shared WebGL2 fullscreen helpers ----
    const fsGeo = new THREE.BufferGeometry();
    fsGeo.setAttribute('position', new THREE.BufferAttribute(new Float32Array([-1, -1, 0, 3, -1, 0, -1, 3, 0]), 3));
    const fsScene = new THREE.Scene();
    const fsCam = new THREE.Camera();
    const fsQuad = new THREE.Mesh(fsGeo, null);
    fsQuad.frustumCulled = false;
    fsScene.add(fsQuad);

    const VS_QUAD = 'varying vec2 vUv; void main(){ vUv = position.xy * 0.5 + 0.5; gl_Position = vec4(position.xy, 0.0, 1.0); }';
    const ACES_GLSL = `
      vec3 RRTAndODTFit(vec3 v){ vec3 a = v * (v + 0.0245786) - 0.000090537; vec3 b = v * (0.983729 * v + 0.4329510) + 0.238081; return a / b; }
      vec3 acesGrade(vec3 c){
        const mat3 I = mat3(vec3(0.59719, 0.07600, 0.02840), vec3(0.35458, 0.90834, 0.13383), vec3(0.04823, 0.01566, 0.83777));
        const mat3 O = mat3(vec3(1.60475, -0.10208, -0.00327), vec3(-0.53108, 1.10813, -0.07276), vec3(-0.07367, -0.00605, 1.07602));
        c = I * (c / 0.6); c = RRTAndODTFit(c); c = clamp(O * c, 0.0, 1.0);
        float l = dot(c, vec3(0.2126, 0.7152, 0.0722));
        c = mix(vec3(l), c, 1.06);
        c += (vec3(-0.002, 0.003, 0.012) * (1.0 - l) + vec3(0.014, 0.006, -0.010) * l);
        c = mix(c, c * c * (3.0 - 2.0 * c), 0.44);
        return pow(max(c, 0.0), vec3(1.0 / 2.2));
      }`;

    async function renderMatToPng(rel, mat, w, h, flipY = true) {
      const rt = new THREE.WebGLRenderTarget(w, h, {
        minFilter: THREE.LinearFilter, magFilter: THREE.LinearFilter,
        depthBuffer: false, stencilBuffer: false,
      });
      fsQuad.material = mat;
      R.setRenderTarget(rt);
      R.render(fsScene, fsCam);
      const px = new Uint8Array(w * h * 4);
      R.readRenderTargetPixels(rt, 0, 0, w, h, px);
      R.setRenderTarget(null);
      rt.dispose();
      mat.dispose();
      const cv = document.createElement('canvas');
      cv.width = w; cv.height = h;
      const ctx = cv.getContext('2d');
      const img = ctx.createImageData(w, h);
      const dst = img.data;
      for (let y = 0; y < h; y++) {
        const sy = flipY ? (h - 1 - y) : y;
        dst.set(px.subarray(sy * w * 4, (sy + 1) * w * 4), y * w * 4);
      }
      ctx.putImageData(img, 0, 0);
      await saveCanvasPng(rel, cv);
    }

    // ---- Compact Binary Writers: .cmesh & .cinst ----
    // Computes smooth Mikk-like per-vertex tangents from UV0 + normals
    function computeTangents(pos, nor, uv, idx) {
      const nv = pos.length / 3;
      const t1 = new Float32Array(nv * 3);
      const t2 = new Float32Array(nv * 3);
      const nIdx = idx.length;
      for (let k = 0; k < nIdx; k += 3) {
        const i0 = idx[k], i1 = idx[k + 1], i2 = idx[k + 2];
        const x0 = pos[i0 * 3], y0 = pos[i0 * 3 + 1], z0 = pos[i0 * 3 + 2];
        const x1 = pos[i1 * 3], y1 = pos[i1 * 3 + 1], z1 = pos[i1 * 3 + 2];
        const x2 = pos[i2 * 3], y2 = pos[i2 * 3 + 1], z2 = pos[i2 * 3 + 2];
        const u0 = uv[i0 * 2], v0 = uv[i0 * 2 + 1];
        const u1 = uv[i1 * 2], v1 = uv[i1 * 2 + 1];
        const u2 = uv[i2 * 2], v2 = uv[i2 * 2 + 1];
        const ex1 = x1 - x0, ey1 = y1 - y0, ez1 = z1 - z0;
        const ex2 = x2 - x0, ey2 = y2 - y0, ez2 = z2 - z0;
        const du1 = u1 - u0, dv1 = v1 - v0;
        const du2 = u2 - u0, dv2 = v2 - v0;
        const det = du1 * dv2 - du2 * dv1;
        if (Math.abs(det) < 1e-10) continue;
        const r = 1.0 / det;
        const sx = (dv2 * ex1 - dv1 * ex2) * r, sy = (dv2 * ey1 - dv1 * ey2) * r, sz = (dv2 * ez1 - dv1 * ez2) * r;
        const bx = (du1 * ex2 - du2 * ex1) * r, by = (du1 * ey2 - du2 * ey1) * r, bz = (du1 * ez2 - du2 * ez1) * r;
        for (const vi of [i0, i1, i2]) {
          t1[vi * 3] += sx; t1[vi * 3 + 1] += sy; t1[vi * 3 + 2] += sz;
          t2[vi * 3] += bx; t2[vi * 3 + 1] += by; t2[vi * 3 + 2] += bz;
        }
      }
      const tan = new Float32Array(nv * 4);
      for (let i = 0; i < nv; i++) {
        const nx = nor[i * 3], ny = nor[i * 3 + 1], nz = nor[i * 3 + 2];
        let tx = t1[i * 3], ty = t1[i * 3 + 1], tz = t1[i * 3 + 2];
        const dot = nx * tx + ny * ty + nz * tz;
        tx -= nx * dot; ty -= ny * dot; tz -= nz * dot;
        let len = Math.hypot(tx, ty, tz);
        if (len < 1e-5) {
          // Fallback orthonormal tangent
          if (Math.abs(ny) < 0.9) { tx = nz; ty = 0; tz = -nx; }
          else { tx = 1; ty = 0; tz = 0; }
          len = Math.hypot(tx, ty, tz) || 1;
        }
        tx /= len; ty /= len; tz /= len;
        const cx = ny * tz - nz * ty, cy = nz * tx - nx * tz, cz = nx * ty - ny * tx;
        const w = (cx * t2[i * 3] + cy * t2[i * 3 + 1] + cz * t2[i * 3 + 2]) < 0 ? -1 : 1;
        tan[i * 4] = tx; tan[i * 4 + 1] = ty; tan[i * 4 + 2] = tz; tan[i * 4 + 3] = w;
      }
      return tan;
    }

    function encodeCMesh(pos, nor, uv, idx, tan = null) {
      const nv = pos.length / 3;
      const ni = idx.length;
      const useU32 = nv > 65535;
      const hasTan = !!tan;
      const flags = (hasTan ? 1 : 0) | (useU32 ? 4 : 0);
      const vStride = hasTan ? 48 : 32; // pos(12)+nor(12)+uv(8)+[tan(16)]
      const iBytes = ni * (useU32 ? 4 : 2);
      const headerBytes = 44; // magic(4)+ver(4)+flags(4)+nv(4)+ni(4)+center(12)+half(12)
      const buf = new ArrayBuffer(headerBytes + nv * vStride + iBytes);
      const dv = new DataView(buf);
      let minX = 1e9, minY = 1e9, minZ = 1e9, maxX = -1e9, maxY = -1e9, maxZ = -1e9;
      for (let i = 0; i < nv; i++) {
        const x = pos[i * 3], y = pos[i * 3 + 1], z = pos[i * 3 + 2];
        if (x < minX) minX = x; if (y < minY) minY = y; if (z < minZ) minZ = z;
        if (x > maxX) maxX = x; if (y > maxY) maxY = y; if (z > maxZ) maxZ = z;
      }
      if (nv === 0) { minX = minY = minZ = maxX = maxY = maxZ = 0; }
      dv.setUint8(0, 67); dv.setUint8(1, 77); dv.setUint8(2, 83); dv.setUint8(3, 72); // CMSH
      dv.setUint32(4, 1, true);
      dv.setUint32(8, flags, true);
      dv.setUint32(12, nv, true);
      dv.setUint32(16, ni, true);
      dv.setFloat32(20, (minX + maxX) * 0.5, true);
      dv.setFloat32(24, (minY + maxY) * 0.5, true);
      dv.setFloat32(28, (minZ + maxZ) * 0.5, true);
      dv.setFloat32(32, Math.max((maxX - minX) * 0.5, 0.01), true);
      dv.setFloat32(36, Math.max((maxY - minY) * 0.5, 0.01), true);
      dv.setFloat32(40, Math.max((maxZ - minZ) * 0.5, 0.01), true);
      let o = headerBytes;
      for (let i = 0; i < nv; i++) {
        dv.setFloat32(o, pos[i * 3], true); dv.setFloat32(o + 4, pos[i * 3 + 1], true); dv.setFloat32(o + 8, pos[i * 3 + 2], true);
        let nx = nor[i * 3], ny = nor[i * 3 + 1], nz = nor[i * 3 + 2];
        const nl = Math.hypot(nx, ny, nz) || 1;
        dv.setFloat32(o + 12, nx / nl, true); dv.setFloat32(o + 16, ny / nl, true); dv.setFloat32(o + 20, nz / nl, true);
        dv.setFloat32(o + 24, uv[i * 2], true); dv.setFloat32(o + 28, uv[i * 2 + 1], true);
        if (hasTan) {
          dv.setFloat32(o + 32, tan[i * 4], true); dv.setFloat32(o + 36, tan[i * 4 + 1], true);
          dv.setFloat32(o + 40, tan[i * 4 + 2], true); dv.setFloat32(o + 44, tan[i * 4 + 3], true);
        }
        o += vStride;
      }
      if (useU32) {
        for (let k = 0; k < ni; k++) { dv.setUint32(o, idx[k], true); o += 4; }
      } else {
        for (let k = 0; k < ni; k++) { dv.setUint16(o, idx[k], true); o += 2; }
      }
      return buf;
    }

    function encodeCInst(list) {
      // list: array of [px, py, pz, qx, qy, qz, qw, sx, sy, sz]
      const n = list.length;
      const buf = new ArrayBuffer(8 + n * 40);
      const dv = new DataView(buf);
      dv.setUint8(0, 67); dv.setUint8(1, 73); dv.setUint8(2, 78); dv.setUint8(3, 83); // CINS
      dv.setUint32(4, n, true);
      let o = 8;
      for (let i = 0; i < n; i++) {
        const a = list[i];
        for (let k = 0; k < 10; k++) { dv.setFloat32(o, a[k], true); o += 4; }
      }
      return buf;
    }

    function geoToArrays(g, bakeMat = null) {
      const pAttr = g.attributes.position;
      const nAttr = g.attributes.normal;
      const uAttr = g.attributes.uv;
      const nv = pAttr.count;
      const pos = new Float32Array(nv * 3);
      const nor = new Float32Array(nv * 3);
      const uv = new Float32Array(nv * 2);
      const v = new THREE.Vector3(), nm = new THREE.Matrix3();
      if (bakeMat) nm.getNormalMatrix(bakeMat);
      for (let i = 0; i < nv; i++) {
        v.fromBufferAttribute(pAttr, i);
        if (bakeMat) v.applyMatrix4(bakeMat);
        pos[i * 3] = v.x; pos[i * 3 + 1] = v.y; pos[i * 3 + 2] = v.z;
        if (nAttr) {
          v.fromBufferAttribute(nAttr, i);
          if (bakeMat) v.applyMatrix3(nm).normalize();
          nor[i * 3] = v.x; nor[i * 3 + 1] = v.y; nor[i * 3 + 2] = v.z;
        } else { nor[i * 3 + 1] = 1; }
        if (uAttr) { uv[i * 2] = uAttr.getX(i); uv[i * 2 + 1] = uAttr.getY(i); }
      }
      let idx;
      if (g.index) {
        idx = Uint32Array.from(g.index.array);
      } else {
        idx = new Uint32Array(nv);
        for (let i = 0; i < nv; i++) idx[i] = i;
      }
      return { pos, nor, uv, idx };
    }

    // =========================================================================
    // PHASE 1: 4K VOLUMETRIC CLOUD SKY PANORAMAS + IBL ENVIRONMENT MAPS
    // =========================================================================
    await log('Phase 1: Baking 4K volumetric cloud skies (dusk & storm) + IBL...');
    async function bakeSkyEquirect(t, rawName, iblName, skyW = 4096, skyH = 2048) {
      frame(t);
      const cubeRT = new THREE.WebGLCubeRenderTarget(1024, { type: THREE.HalfFloatType });
      const skyOnlyScene = new THREE.Scene();
      const skyClone = new THREE.Mesh(Sky.mesh.geometry, Sky.mesh.material);
      skyClone.frustumCulled = false;
      skyOnlyScene.add(skyClone);
      const cc = new THREE.CubeCamera(0.1, 100, cubeRT);
      const camPos = G.camera.position.clone();
      cc.position.set(0, 0, 0);
      // Render all 6 faces with Sky.update(faceCam, t) so uPI/uCW match each face!
      const dirs = [
        [1, 0, 0, 0, -1, 0], [-1, 0, 0, 0, -1, 0],
        [0, 1, 0, 0, 0, 1], [0, -1, 0, 0, 0, -1],
        [0, 0, 1, 0, -1, 0], [0, 0, -1, 0, -1, 0],
      ];
      const fc = new THREE.PerspectiveCamera(90, 1, 0.1, 100);
      for (let f = 0; f < 6; f++) {
        const d = dirs[f];
        fc.position.set(0, 0, 0);
        fc.up.set(d[3], d[4], d[5]);
        fc.lookAt(d[0], d[1], d[2]);
        fc.updateProjectionMatrix();
        fc.updateMatrixWorld(true);
        Sky.update(fc, t);
        R.setRenderTarget(cubeRT, f);
        R.render(skyOnlyScene, fc);
      }
      R.setRenderTarget(null);
      Sky.update(G.camera, t);

      // Convert cubemap -> 4096x2048 equirectangular (with exact ACES film grade!)
      // NOTE: u = 0.5 -> -Z (forward along valley), u = 0 -> +Z, v = 1 -> +Y (zenith), v = 0 -> -Y
      const eqMat = new THREE.ShaderMaterial({
        uniforms: { tCube: { value: cubeRT.texture }, uGrade: { value: 1.0 } },
        vertexShader: VS_QUAD,
        fragmentShader: `
          uniform samplerCube tCube; uniform float uGrade; varying vec2 vUv;
          ${ACES_GLSL}
          void main() {
            float phi = (vUv.x - 0.5) * 6.2831853; // u=0.5 -> phi=0 -> -Z
            float theta = (vUv.y - 0.5) * 3.14159265; // v=1 -> +Y, v=0 -> -Y
            vec3 dir = vec3(cos(theta) * sin(phi), sin(theta), -cos(theta) * cos(phi));
            vec3 c = textureCube(tCube, dir).rgb;
            if (uGrade > 0.5) c = acesGrade(c);
            else c = pow(clamp(c / (1.0 + c * 0.45), 0.0, 1.0), vec3(1.0 / 2.2));
            gl_FragColor = vec4(c, 1.0);
          }`,
        depthTest: false, depthWrite: false,
      });
      await renderMatToPng('_raw/' + rawName, eqMat, skyW, skyH, true);

      // Also save 512x256 IBL equirectangular PNG (softly compressed dynamic range for crisp PBR IBL)
      const iblMat = new THREE.ShaderMaterial({
        uniforms: { tCube: { value: cubeRT.texture } },
        vertexShader: VS_QUAD,
        fragmentShader: `
          uniform samplerCube tCube; varying vec2 vUv;
          void main() {
            float phi = (vUv.x - 0.5) * 6.2831853;
            float theta = (vUv.y - 0.5) * 3.14159265;
            vec3 dir = vec3(cos(theta) * sin(phi), sin(theta), -cos(theta) * cos(phi));
            vec3 c = textureCube(tCube, dir).rgb;
            c = clamp(c * 0.85, 0.0, 4.0);
            c = c / (1.0 + c * 0.35);
            gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
          }`,
        depthTest: false, depthWrite: false,
      });
      await renderMatToPng('sky/' + iblName, iblMat, 512, 256, true);
      cubeRT.dispose();
    }
    await bakeSkyEquirect(4.0, 'sky_dusk.png', 'ibl_dusk.png', 4096, 2048);
    await bakeSkyEquirect(38.0, 'sky_storm.png', 'ibl_storm.png', 4096, 2048);

    // =========================================================================
    // PHASE 2: 2048x2048 ULTRA-HD DRAGON BODY SCALE + BELLY PBR MAPS (RED & WHITE)
    // =========================================================================
    await log('Phase 2: Baking 2048x2048 overlapping keeled dragon scale PBR textures...');
    const DSCALE_GLSL = `
      ${M.GLSL_NOISE}
      float dScale(vec2 p, float per, out vec2 g, out float rim, out float id, out float occ, out vec2 lq){
        rim = 0.0; id = 0.5; occ = 1.0; g = vec2(0.0); lq = vec2(0.0); float em = 9.0, j0 = floor(p.y - 1.31);
        for (int k = 0; k < 4; k++){
          if (k == 0 && p.y - j0 > 1.58) continue;
          float j = j0 + float(k), off = mod(j, 2.0) * 0.5, ix = floor(p.x - off);
          for (int c = 0; c < 2; c++){
            float cx = ix + float(c) + off;
            vec2 q = vec2((p.x - cx) / 0.575, (p.y - (j + 0.45)) / 0.86);
            float e = dot(q, q);
            if (e < 1.0){
              float ty = clamp((p.y - (j - 0.41)) / 1.72, 0.0, 1.0);
              float u = clamp((e - 0.72) / 0.28, 0.0, 1.0);
              float s = u * u * (3.0 - 2.0 * u), ds = 6.0 * u * (1.0 - u) / 0.28;
              float kq = exp(-q.x * q.x * 18.0), kt = smoothstep(0.10, 0.50, ty) * 0.10, body = 0.30 + 0.70 * ty + kq * kt;
              g = -ds * body * vec2(q.x / 0.2875, q.y / 0.43) + (1.0 - s) * vec2(-36.0 * q.x * kq * kt / 0.575, 0.407);
              rim = s * smoothstep(0.25, 0.60, ty);
              id = hash21(vec2(mod(cx, per) * 7.0 + 0.5, mod(j, 16.0)));
              occ = smoothstep(1.0, 1.55, em);
              lq = q;
              return (1.0 - s) * body;
            }
            em = min(em, e);
          }
        }
        return 0.0;
      }`;

    async function bakeDragonBodyMaps(palName, pal) {
      const ROWS_PER_TILE = 16.0; // tiles seamlessly along u (every 16 scale rows ~ 8.96m)
      const SCALES_AROUND = 44.0; // full circumference along v (0..1)
      const uniforms = {
        uBody: { value: new THREE.Vector3(...pal.body) },
        uDeep: { value: new THREE.Vector3(...pal.deep) },
        uFlank: { value: new THREE.Vector3(...pal.flank) },
        uBelly: { value: new THREE.Vector3(...pal.belly) },
        uGroove: { value: new THREE.Vector3(...pal.groove) },
        uAccent: { value: new THREE.Vector4(...pal.accent) },
        uRim: { value: new THREE.Vector4(...pal.rim) },
        uEmber: { value: new THREE.Vector3(...pal.ember) },
        uPearl: { value: new THREE.Vector4(...pal.pearl) },
        uMode: { value: 0 },
      };
      const fs = `
        varying vec2 vUv;
        uniform vec3 uBody, uDeep, uFlank, uBelly, uGroove, uEmber;
        uniform vec4 uAccent, uRim, uPearl;
        uniform int uMode;
        ${DSCALE_GLSL}
        void main() {
          float ang = vUv.y; // 0..1 around circumference (sin(phi) > 0 is dorsal back at 0.25, belly at 0.75)
          float phi = ang * 6.2831853;
          float sn = sin(phi);
          float kB = smoothstep(-0.45, -0.80, sn);
          float dors = smoothstep(0.72, 0.98, sn);
          vec3 base = mix(uBody, uDeep, dors * 0.8);
          base = mix(base, uFlank, 0.45 * smoothstep(0.10, -0.40, sn) * (1.0 - kB));
          base = mix(base, uBelly, kB);

          vec2 p = vec2(ang * ${SCALES_AROUND.toFixed(1)}, vUv.x * ${ROWS_PER_TILE.toFixed(1)});
          vec2 g, q; float rim, id, occ;
          float h = dScale(p, ${SCALES_AROUND.toFixed(1)}, g, rim, id, occ, q);
          float e = dot(q, q), ring = sin(e * 24.0 + id * 31.0), open = occ * smoothstep(0.0, 0.30, h);
          vec3 sc = base * (0.72 + 0.52 * id) * mix(0.72, 1.12, smoothstep(-0.8, 0.9, q.y)) * (1.0 - 0.06 * (0.5 + 0.5 * ring));
          sc = mix(sc, uAccent.rgb, smoothstep(0.80, 0.98, id) * uAccent.a);
          sc = mix(sc, uRim.rgb, rim * uRim.a * 1.15);
          sc *= mix(uGroove, vec3(1.0), open);
          if (uPearl.a > 0.0) {
            vec3 iri = 0.5 + 0.5 * cos(6.2832 * (0.5 + id * 0.55 + vec3(0.0, 0.33, 0.67)));
            sc *= mix(vec3(1.0), 0.82 + 0.36 * iri, uPearl.a * 0.75);
          }

          // Belly shingled plates (tile seamlessly every 2.05 rows -> use 2.0 rows for exact seamless loop over 16!)
          float cb = clamp((ang - 0.75) / 0.176, -1.0, 1.0);
          float py = p.y / 2.0 + 0.34 * cb * cb;
          float pl = fract(py);
          float pid = hash11(mod(floor(py), 8.0) * 0.731 + 3.1);
          float plh = smoothstep(0.0, 0.10, pl) * smoothstep(1.0, 0.82, pl);
          float bSh = min(smoothstep(0.0, 0.24, pl), 1.0 - smoothstep(0.95, 1.0, pl));
          float bLip = smoothstep(0.78, 0.92, pl) * (1.0 - smoothstep(0.95, 1.0, pl));
          float bTone = mix(0.42, 1.0, bSh) * (0.85 + 0.20 * pl) * (1.0 + 0.26 * bLip) * (0.93 + 0.14 * pid);
          vec3 be = base * bTone * (1.0 - 0.06 * (0.5 + 0.5 * sin(pl * 44.0))) * (1.0 - 0.22 * cb * cb);
          float bGrad = (1.0 * (1.0 - bSh) + 0.25 * bSh * (1.0 - bLip) - 1.4 * smoothstep(0.90, 1.0, pl));

          vec3 col = mix(sc, be, kB);
          vec2 gs = clamp(g, -3.0, 3.0) * 0.55 - 0.16 * q * cos(e * 24.0 + id * 31.0);
          vec2 dGrad = mix(gs, vec2(0.0, bGrad * 0.9), kB);
          // Tangent frame on body tube: T = +u (along body -> dGrad.y), B = +v (around -> dGrad.x)
          vec3 nrm = normalize(vec3(-dGrad.y * 0.65, -dGrad.x * 0.65, 1.0));
          float rough = mix(mix(mix(0.44, 0.28, id), 0.20, rim), mix(0.40, 0.26, bLip), kB);
          float metal = mix(0.10 + 0.68 * rim, 0.04, kB);
          float groove = (1.0 - open) * (1.0 - kB) + (1.0 - plh) * kB;
          vec3 emis = clamp(uEmber * groove * groove * 0.35, 0.0, 1.0);

          if (uMode == 0) {
            gl_FragColor = vec4(pow(clamp(col, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
          } else if (uMode == 1) {
            gl_FragColor = vec4(nrm * 0.5 + 0.5, 1.0);
          } else if (uMode == 2) {
            gl_FragColor = vec4(vec3(metal), 1.0);
          } else if (uMode == 3) {
            gl_FragColor = vec4(vec3(rough), 1.0);
          } else {
            gl_FragColor = vec4(pow(emis, vec3(1.0 / 2.2)), 1.0);
          }
        }`;
      const outputs = [
        [0, `textures/dragon_${palName}_body_albedo.png`, 2048, 2048],
        [1, `textures/dragon_${palName}_body_normal.png`, 2048, 2048],
        [2, `textures/dragon_${palName}_body_metallic.png`, 1024, 1024],
        [3, `textures/dragon_${palName}_body_roughness.png`, 1024, 1024],
        [4, `textures/dragon_${palName}_body_emissive.png`, 1024, 1024],
      ];
      for (const [mode, path, w, h] of outputs) {
        const u = {};
        for (const k in uniforms) u[k] = { value: uniforms[k].value };
        u.uMode = { value: mode };
        await renderMatToPng(path, new THREE.ShaderMaterial({ uniforms: u, vertexShader: VS_QUAD, fragmentShader: fs, depthTest: false, depthWrite: false }), w, h, true);
      }
    }
    await bakeDragonBodyMaps('red', M.DragonLook.PAL.red);
    await bakeDragonBodyMaps('white', M.DragonLook.PAL.white);

    // =========================================================================
    // PHASE 3: 1:1 SCULPTED DRAGON HEAD, JAW, LEGS + GPU UV-SPACE SHADER BAKING!
    // =========================================================================
    await log('Phase 3: Extracting SDF dragon head/jaw/antlers/teeth/frills/lids/legs & UV-baking 2K PBR maps...');
    // Collect meshes from Dragon.red.look and Dragon.white.look
    const redLook = M.Dragon.red.look;
    const whiteLook = M.Dragon.white.look;

    // Build clean non-overlapping UV0 + seam-split geometry for a polar-mapped SDF mesh (gUp, gJaw, legR)
    function preparePolarMesh(srcGeo, mode) {
      const pA = srcGeo.attributes.position, nA = srcGeo.attributes.normal;
      const cA = srcGeo.attributes.color, qA = srcGeo.attributes.aQ;
      const uA = srcGeo.attributes.uv, kA = srcGeo.attributes.aK;
      const mkA = srcGeo.attributes.aMk, tA = srcGeo.attributes.aT;
      const idx = srcGeo.index.array;
      const nv = pA.count;
      // Find u range
      let uMin = 1e9, uMax = -1e9;
      for (let i = 0; i < nv; i++) {
        const u = uA.getX(i);
        if (u < uMin) uMin = u;
        if (u > uMax) uMax = u;
      }
      const uSpan = Math.max(uMax - uMin, 1e-4);
      // Duplicate vertices cleanly per triangle group (outer vs inner mouth) & fix atan2 wrap seam
      const outPos = [], outNor = [], outUv = [], outCol = [], outQ = [], outAlong = [], outK = [], outMk = [], outT = [], outIdx = [];
      const vertMap = new Map();
      function addV(srcI, uNorm, vNorm) {
        const key = `${srcI}_${Math.round(uNorm * 10000)}_${Math.round(vNorm * 10000)}`;
        let ni = vertMap.get(key);
        if (ni !== undefined) return ni;
        ni = outPos.length / 3;
        vertMap.set(key, ni);
        outPos.push(pA.getX(srcI), pA.getY(srcI), pA.getZ(srcI));
        outNor.push(nA.getX(srcI), nA.getY(srcI), nA.getZ(srcI));
        outUv.push(uNorm, vNorm);
        outCol.push(cA.getX(srcI), cA.getY(srcI), cA.getZ(srcI));
        outQ.push(qA.getX(srcI), qA.getY(srcI));
        outAlong.push(uA.getX(srcI));
        outK.push(kA.getX(srcI));
        outMk.push(mkA.getX(srcI), mkA.getY(srcI), mkA.getZ(srcI), mkA.getW(srcI));
        outT.push(tA.getX(srcI), tA.getY(srcI), tA.getZ(srcI));
        return ni;
      }
      for (let k = 0; k < idx.length; k += 3) {
        const a = idx[k], b = idx[k + 1], c = idx[k + 2];
        const isMouth = mode !== 'leg' && ((mkA.getX(a) + mkA.getX(b) + mkA.getX(c)) / 3.0 > 0.45);
        if (isMouth) {
          // Inner mouth palate/floor: map planar (z, x) into right strip u in [0.76, 0.98], v in [0.05, 0.95]
          const tri = [a, b, c].map((i) => {
            const px = pA.getX(i), pz = pA.getZ(i);
            const uN = 0.76 + THREE.MathUtils.clamp((pz + 3.5) / 13.0, 0, 1) * 0.22;
            const vN = 0.05 + THREE.MathUtils.clamp((px + 3.0) / 6.0, 0, 1) * 0.90;
            return addV(i, uN, vN);
          });
          outIdx.push(tri[0], tri[1], tri[2]);
        } else {
          // Outer surface: polar unwrap into u in [0.01, 0.72] (or [0.01, 0.99] for leg), v in [0.01, 0.99]
          const uMaxZone = mode === 'leg' ? 0.98 : 0.72;
          const vs = [a, b, c].map((i) => Math.atan2(qA.getY(i), qA.getX(i)) / (Math.PI * 2) + 0.5);
          const vmin = Math.min(vs[0], vs[1], vs[2]), vmax = Math.max(vs[0], vs[1], vs[2]);
          if (vmax - vmin > 0.5) {
            for (let j = 0; j < 3; j++) if (vs[j] < 0.5) vs[j] += 1.0;
          }
          // Compress v slightly to [0.02, 0.96] when wrapped so seam vertices stay inside [0, 1]
          const tri = [a, b, c].map((i, j) => {
            const uN = 0.01 + ((uA.getX(i) - uMin) / uSpan) * (uMaxZone - 0.01);
            const vN = 0.02 + (vs[j] / 1.15) * 0.94;
            return addV(i, uN, vN);
          });
          outIdx.push(tri[0], tri[1], tri[2]);
        }
      }
      const pos = new Float32Array(outPos), nor = new Float32Array(outNor), uv = new Float32Array(outUv);
      const idxArr = new Uint32Array(outIdx);
      const tan = computeTangents(pos, nor, uv, idxArr);
      const g = new THREE.BufferGeometry();
      g.setAttribute('position', new THREE.BufferAttribute(pos, 3));
      g.setAttribute('normal', new THREE.BufferAttribute(nor, 3));
      g.setAttribute('uv', new THREE.BufferAttribute(uv, 2));
      g.setAttribute('tangent', new THREE.BufferAttribute(tan, 4));
      g.setAttribute('color', new THREE.BufferAttribute(new Float32Array(outCol), 3));
      g.setAttribute('aQ', new THREE.BufferAttribute(new Float32Array(outQ), 2));
      g.setAttribute('aAlong', new THREE.BufferAttribute(new Float32Array(outAlong), 1));
      g.setAttribute('aK', new THREE.BufferAttribute(new Float32Array(outK), 1));
      g.setAttribute('aMk', new THREE.BufferAttribute(new Float32Array(outMk), 4));
      g.setAttribute('aT', new THREE.BufferAttribute(new Float32Array(outT), 3));
      g.setIndex(new THREE.BufferAttribute(idxArr, 1));
      return { g, pos, nor, uv, tan, idx: idxArr };
    }

    // Dilation shader: expands non-zero alpha pixels into empty UV margin so mipmaps never bleed black!
    const dilateMat = new THREE.ShaderMaterial({
      uniforms: { tSrc: { value: null }, uStep: { value: new THREE.Vector2() } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        uniform sampler2D tSrc; uniform vec2 uStep; varying vec2 vUv;
        void main() {
          vec4 c = texture2D(tSrc, vUv);
          if (c.a > 0.5) { gl_FragColor = c; return; }
          vec4 sum = vec4(0.0); float w = 0.0;
          for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
            if (dx == 0 && dy == 0) continue;
            vec4 s = texture2D(tSrc, vUv + vec2(float(dx), float(dy)) * uStep);
            if (s.a > 0.5) { sum += s; w += 1.0; }
          }
          gl_FragColor = w > 0.0 ? vec4(sum.rgb / w, 1.0) : c;
        }`,
      depthTest: false, depthWrite: false,
    });

    async function bakeUvSpaceMaps(prep, pal, kind, prefix, sizeAlbedo, sizeAux) {
      const isHead = kind === 'head';
      const uSc = isHead ? new THREE.Vector3(48, 48 / 6.85, 0.24) : new THREE.Vector3(24, 24 / 6.85, 0.28);
      const bakeScene = new THREE.Scene();
      const bakeCam = new THREE.Camera();
      const bakeVS = `
        attribute vec4 tangent; attribute vec2 aQ; attribute float aAlong; attribute float aK; attribute vec4 aMk; attribute vec3 aT;
        varying vec3 vCol, vN, vTan, vAT; varying float vTanW, vAlong, vK; varying vec2 vQ; varying vec4 vMk;
        void main() {
          vCol = color; vN = normalize(normal); vTan = normalize(tangent.xyz); vTanW = tangent.w;
          vAT = normalize(aT); vQ = aQ; vAlong = aAlong; vK = aK; vMk = aMk;
          gl_Position = vec4(uv * 2.0 - 1.0, 0.0, 1.0);
        }`;
      const bakeFS = `
        varying vec3 vCol, vN, vTan, vAT; varying float vTanW, vAlong, vK; varying vec2 vQ; varying vec4 vMk;
        uniform vec3 uSc, uGroove, uEmber, uFlesh, uSelf;
        uniform vec4 uAccent, uRim, uPearl;
        uniform int uMode;
        ${DSCALE_GLSL}
        void main() {
          float ang = atan(vQ.y, vQ.x) * 0.15915494 + 0.5;
          vec2 p = vec2(ang * uSc.x, vAlong * uSc.y);
          float kB = clamp(vK, 0.0, 1.0), kF = vMk.x, kH = vMk.y, kS = vMk.z, kN = clamp(kF + kH + kS, 0.0, 1.0);
          vec2 g, q; float rim, id, occ, h = dScale(p, uSc.x, g, rim, id, occ, q);
          ${isHead ? `
          if (vMk.w > 0.004) {
            vec2 g2, q2; float r2, i2, o2, h2 = dScale(vec2(p.x * 0.5, p.y * 0.5 + 3.7), uSc.x * 0.5, g2, r2, i2, o2, q2);
            float w = smoothstep(0.25, 0.75, vMk.w);
            h = mix(h, h2, w); g = mix(g, g2 * 0.6, w); rim = mix(rim, r2, w); id = mix(id, i2, w); occ = mix(occ, o2, w); q = mix(q, q2, w);
          }` : ''}
          float e = dot(q, q), ring = sin(e * 24.0 + id * 31.0), open = occ * smoothstep(0.0, 0.30, h);
          vec3 base = vCol;
          vec3 sc = base * (0.72 + 0.52 * id) * mix(0.72, 1.12, smoothstep(-0.8, 0.9, q.y)) * (1.0 - 0.06 * (0.5 + 0.5 * ring));
          sc = mix(sc, uAccent.rgb, smoothstep(0.80, 0.98, id) * uAccent.a);
          sc = mix(sc, uRim.rgb, rim * uRim.a * 1.15);
          sc *= mix(uGroove, vec3(1.0), open);
          float bf = ${isHead ? 'smoothstep(4.3, 5.7, vAlong)' : '1.0'};
          float pl = fract(p.y / 2.05), plh = mix(1.0, smoothstep(0.0, 0.10, pl) * smoothstep(1.0, 0.82, pl), bf);
          vec3 be = base * mix(0.45, 1.0, plh) * (1.0 - 0.07 * bf * (0.5 + 0.5 * sin(pl * 44.0)));
          float bGrad = (smoothstep(0.0, 0.10, pl) - smoothstep(0.84, 1.0, pl)) * 1.4 * bf;
          vec3 col = mix(sc, be, kB);
          float rph = p.y * 0.85 + 0.9 * sin(p.x * 0.55), rug = 1.0 - pow(abs(sin(rph)), 0.35);
          vec2 pc = vQ * 52.0 + vAlong * vec2(15.0, 23.0);
          float rgm = ${isHead ? '1.0 - smoothstep(0.24, 0.40, abs(vQ.x))' : '1.0'};
          float peb = 0.5; vec2 pbn = vec2(0.0);
          if (kS > 0.002) { peb = vnoise(pc); pbn = vec2(vnoise(pc + 7.0), vnoise(pc + 13.0)) - 0.5; }
          col = mix(col, base * (0.84 + 0.30 * abs(2.0 * peb - 1.0)), kS);
          if (kH > 0.002) col = mix(col, base * (0.86 + 0.28 * vnoise(vec2(p.x * 5.0, p.y * 0.5))), kH);
          col = mix(col, base * (1.0 - 0.45 * rug * rgm), kF);
          if (uPearl.a > 0.0) {
            vec3 iri = 0.5 + 0.5 * cos(6.2832 * (0.5 + id * 0.55 + vec3(0.0, 0.33, 0.67)));
            col *= mix(vec3(1.0), 0.82 + 0.36 * iri, uPearl.a * 0.7 * (1.0 - kN) * (1.0 - kB * 0.5));
          }
          vec2 gs = clamp(g, -3.0, 3.0) * 0.50 - 0.16 * q * cos(e * 24.0 + id * 31.0);
          vec2 dGrad = mix(gs, vec2(0.0, bGrad), kB) * (1.0 - kN)
                     + vec2(0.0, 0.45 * rgm * sin(2.0 * rph) * (1.0 - rug)) * kF + pbn * (0.5 * kS);
          // Convert object-space normal perturbation into the mesh's tangent frame (vTan, B_uv, vN)
          vec3 N = normalize(vN);
          vec3 Tn = vAT - N * dot(vAT, N); Tn /= max(length(Tn), 1e-4);
          vec3 Bn = cross(N, Tn);
          vec3 pN = normalize(N - (Bn * dGrad.x + Tn * dGrad.y));
          vec3 mT = normalize(vTan - N * dot(vTan, N));
          vec3 mB = cross(N, mT) * vTanW;
          vec3 tsN = normalize(vec3(dot(pN, mT), dot(pN, mB), max(dot(pN, N), 0.1)));

          float rough = mix(mix(mix(0.44, 0.28, id), 0.22, rim), 0.46, kB);
          rough = mix(rough, 0.42, kS); rough = mix(rough, 0.28, kH); rough = mix(rough, 0.24, kF);
          float metal = mix(0.08 + 0.60 * rim, 0.0, max(kB, kN));
          float groove = (1.0 - open) * (1.0 - kB) + (1.0 - plh) * kB;
          vec3 emis = clamp(uEmber * groove * groove * 0.12 * (1.0 - kN) + uSelf * col * 0.5, 0.0, 1.0);

          if (uMode == 0) gl_FragColor = vec4(pow(clamp(col, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
          else if (uMode == 1) gl_FragColor = vec4(tsN * 0.5 + 0.5, 1.0);
          else if (uMode == 2) gl_FragColor = vec4(vec3(metal), 1.0);
          else if (uMode == 3) gl_FragColor = vec4(vec3(rough), 1.0);
          else gl_FragColor = vec4(pow(emis, vec3(1.0 / 2.2)), 1.0);
        }`;

      const modes = [
        [0, `${prefix}_albedo.png`, sizeAlbedo],
        [1, `${prefix}_normal.png`, sizeAlbedo],
        [2, `${prefix}_metallic.png`, sizeAux],
        [3, `${prefix}_roughness.png`, sizeAux],
        [4, `${prefix}_emissive.png`, sizeAux],
      ];
      for (const [mode, rel, sz] of modes) {
        const rtA = new THREE.WebGLRenderTarget(sz, sz, { depthBuffer: false });
        const rtB = new THREE.WebGLRenderTarget(sz, sz, { depthBuffer: false });
        const mat = new THREE.ShaderMaterial({
          vertexColors: true, side: THREE.DoubleSide, depthTest: false, depthWrite: false,
          uniforms: {
            uSc: { value: uSc }, uGroove: { value: new THREE.Vector3(...pal.groove) },
            uAccent: { value: new THREE.Vector4(...pal.accent) }, uRim: { value: new THREE.Vector4(...pal.rim) },
            uEmber: { value: new THREE.Vector3(...pal.ember) }, uFlesh: { value: new THREE.Vector3(...pal.flesh) },
            uSelf: { value: new THREE.Vector3(...pal.self) }, uPearl: { value: new THREE.Vector4(...pal.pearl) },
            uMode: { value: mode },
          },
          vertexShader: bakeVS, fragmentShader: bakeFS,
        });
        const mesh = new THREE.Mesh(prep.g, mat);
        mesh.frustumCulled = false;
        bakeScene.clear();
        bakeScene.add(mesh);
        R.setRenderTarget(rtA);
        R.setClearColor(mode === 1 ? 0x8080ff : 0x000000, 0);
        R.clear(true, false, false);
        R.render(bakeScene, bakeCam);

        // 10 dilation passes so UV seam borders never bleed black
        let cur = rtA, nxt = rtB;
        dilateMat.uniforms.uStep.value.set(1 / sz, 1 / sz);
        fsQuad.material = dilateMat;
        for (let p = 0; p < 10; p++) {
          dilateMat.uniforms.tSrc.value = cur.texture;
          R.setRenderTarget(nxt);
          R.render(fsScene, fsCam);
          const tmp = cur; cur = nxt; nxt = tmp;
        }
        const px = new Uint8Array(sz * sz * 4);
        R.readRenderTargetPixels(cur, 0, 0, sz, sz, px);
        R.setRenderTarget(null);
        rtA.dispose(); rtB.dispose(); mat.dispose();

        const cv = document.createElement('canvas'); cv.width = sz; cv.height = sz;
        const ctx = cv.getContext('2d');
        const img = ctx.createImageData(sz, sz);
        const dst = img.data;
        for (let y = 0; y < sz; y++) {
          const sy = sz - 1 - y;
          const row = px.subarray(sy * sz * 4, (sy + 1) * sz * 4);
          for (let x = 0; x < sz * 4; x += 4) {
            dst[y * sz * 4 + x] = row[x];
            dst[y * sz * 4 + x + 1] = row[x + 1];
            dst[y * sz * 4 + x + 2] = row[x + 2];
            dst[y * sz * 4 + x + 3] = 255;
          }
        }
        ctx.putImageData(img, 0, 0);
        await saveCanvasPng(rel, cv);
      }
    }

    // Locate head children in redLook.head.group & whiteLook.head.group
    // Order in 58_dlook.js:
    // group.children: [0]=gUp, [1]=gHorn, [2]=teethUp, [3]=jawG(jm, jt, tongue, beardInst),
    //                 [4]=eyeL(ball, lidU, lidL), [5]=eyeR, [6]=throat, [7]=frillR, [8]=frillL, [9]=headManeInst
    const rCh = redLook.head.group.children;
    const wCh = whiteLook.head.group.children;
    const rJawCh = rCh[3].children;
    const wJawCh = wCh[3].children;

    // Head upper skull (Red & White share identical topology, bake both palettes!)
    const prepUpR = preparePolarMesh(rCh[0].geometry, 'head');
    const prepUpW = preparePolarMesh(wCh[0].geometry, 'head');
    await saveBin('meshes/dragon_head_up.cmesh', encodeCMesh(prepUpR.pos, prepUpR.nor, prepUpR.uv, prepUpR.idx, prepUpR.tan));
    await bakeUvSpaceMaps(prepUpR, M.DragonLook.PAL.red, 'head', 'textures/dragon_red_head', 2048, 1024);
    await bakeUvSpaceMaps(prepUpW, M.DragonLook.PAL.white, 'head', 'textures/dragon_white_head', 2048, 1024);

    // Lower jaw (baked in jawG-local coordinates so jaw hinge rotation works cleanly!)
    const jawOff = rJawCh[0].position.clone(); // (0, +0.30*HS, +0.55*HS)
    const jawMat = new THREE.Matrix4().makeTranslation(jawOff.x, jawOff.y, jawOff.z);
    const prepJawR = preparePolarMesh(rJawCh[0].geometry, 'head');
    const prepJawW = preparePolarMesh(wJawCh[0].geometry, 'head');
    // Offset positions of exported jaw mesh by jawOff (so origin is the jaw hinge!)
    const jawPosHinged = new Float32Array(prepJawR.pos.length);
    for (let i = 0; i < prepJawR.pos.length; i += 3) {
      jawPosHinged[i] = prepJawR.pos[i] + jawOff.x;
      jawPosHinged[i + 1] = prepJawR.pos[i + 1] + jawOff.y;
      jawPosHinged[i + 2] = prepJawR.pos[i + 2] + jawOff.z;
    }
    await saveBin('meshes/dragon_head_jaw.cmesh', encodeCMesh(jawPosHinged, prepJawR.nor, prepJawR.uv, prepJawR.idx, prepJawR.tan));
    await bakeUvSpaceMaps(prepJawR, M.DragonLook.PAL.red, 'head', 'textures/dragon_red_jaw', 1024, 512);
    await bakeUvSpaceMaps(prepJawW, M.DragonLook.PAL.white, 'head', 'textures/dragon_white_jaw', 1024, 512);

    // Sculpted muscular 4-talon legs (right & mirrored left)
    const prepLegR_red = preparePolarMesh(redLook.leg.right, 'leg');
    const prepLegR_wht = preparePolarMesh(whiteLook.leg.right, 'leg');
    await saveBin('meshes/dragon_leg_r.cmesh', encodeCMesh(prepLegR_red.pos, prepLegR_red.nor, prepLegR_red.uv, prepLegR_red.idx, prepLegR_red.tan));
    // Mirror legR -> legL keeping exact same UV layout!
    const legLPos = new Float32Array(prepLegR_red.pos), legLNor = new Float32Array(prepLegR_red.nor);
    for (let i = 0; i < legLPos.length; i += 3) { legLPos[i] = -legLPos[i]; legLNor[i] = -legLNor[i]; }
    const legLIdx = new Uint32Array(prepLegR_red.idx);
    for (let i = 0; i < legLIdx.length; i += 3) { const tmp = legLIdx[i + 1]; legLIdx[i + 1] = legLIdx[i + 2]; legLIdx[i + 2] = tmp; }
    const legLTan = computeTangents(legLPos, legLNor, prepLegR_red.uv, legLIdx);
    await saveBin('meshes/dragon_leg_l.cmesh', encodeCMesh(legLPos, legLNor, prepLegR_red.uv, legLIdx, legLTan));
    await bakeUvSpaceMaps(prepLegR_red, M.DragonLook.PAL.red, 'leg', 'textures/dragon_red_leg', 1024, 512);
    await bakeUvSpaceMaps(prepLegR_wht, M.DragonLook.PAL.white, 'leg', 'textures/dragon_white_leg', 1024, 512);

    // Antlers (exact branching cubic Bezier tubes)
    {
      const a = geoToArrays(rCh[1].geometry);
      const tan = computeTangents(a.pos, a.nor, a.uv, a.idx);
      await saveBin('meshes/dragon_antlers.cmesh', encodeCMesh(a.pos, a.nor, a.uv, a.idx, tan));
    }

    // Teeth & gums (split upper & lower into teeth vs gums by red channel / gum color)
    function splitTeethGums(g, xform) {
      const cA = g.attributes.color, pA = g.attributes.position, nA = g.attributes.normal, uA = g.attributes.uv;
      const ix = g.index.array;
      const buildSub = (wantGum) => {
        const pos = [], nor = [], uv = [], idx = [], map = new Int32Array(pA.count).fill(-1);
        const v = new THREE.Vector3(), nm = xform ? new THREE.Matrix3().getNormalMatrix(xform) : null;
        for (let k = 0; k < ix.length; k += 3) {
          const i0 = ix[k];
          // In red palette: gum = [0.50, 0.07, 0.08], ivory = [0.50..0.92, 0.30..0.80, 0.14..0.56] -> gum has green < 0.15
          const isGum = cA.getY(i0) < 0.18;
          if (isGum !== wantGum) continue;
          for (let j = 0; j < 3; j++) {
            const vi = ix[k + j];
            let ni = map[vi];
            if (ni < 0) {
              ni = pos.length / 3; map[vi] = ni;
              v.fromBufferAttribute(pA, vi); if (xform) v.applyMatrix4(xform);
              pos.push(v.x, v.y, v.z);
              v.fromBufferAttribute(nA, vi); if (nm) v.applyMatrix3(nm).normalize();
              nor.push(v.x, v.y, v.z);
              uv.push(uA ? uA.getX(vi) : 0, uA ? uA.getY(vi) : 0);
            }
            idx.push(ni);
          }
        }
        return encodeCMesh(new Float32Array(pos), new Float32Array(nor), new Float32Array(uv), new Uint32Array(idx));
      };
      return { teeth: buildSub(false), gums: buildSub(true) };
    }
    const upMouth = splitTeethGums(rCh[2].geometry, null);
    const loMouth = splitTeethGums(rJawCh[1].geometry, jawMat);
    await saveBin('meshes/dragon_teeth_up.cmesh', upMouth.teeth);
    await saveBin('meshes/dragon_gums_up.cmesh', upMouth.gums);
    await saveBin('meshes/dragon_teeth_lo.cmesh', loMouth.teeth);
    await saveBin('meshes/dragon_gums_lo.cmesh', loMouth.gums);

    // Frills (right & left, exact 6-blade fans; remap uv.x from [-1,1] -> [0,1])
    for (const [ci, name] of [[7, 'dragon_frill_r.cmesh'], [8, 'dragon_frill_l.cmesh']]) {
      const fg = rCh[ci].children[0].geometry;
      const a = geoToArrays(fg);
      for (let i = 0; i < a.uv.length; i += 2) a.uv[i] = a.uv[i] * 0.5 + 0.5;
      const tan = computeTangents(a.pos, a.nor, a.uv, a.idx);
      await saveBin('meshes/' + name, encodeCMesh(a.pos, a.nor, a.uv, a.idx, tan));
    }

    // Eyelids (upper & lower caps)
    {
      const lu = geoToArrays(rCh[4].children[1].geometry);
      const ll = geoToArrays(rCh[4].children[2].geometry);
      await saveBin('meshes/dragon_lid_u.cmesh', encodeCMesh(lu.pos, lu.nor, lu.uv, lu.idx));
      await saveBin('meshes/dragon_lid_l.cmesh', encodeCMesh(ll.pos, ll.nor, ll.uv, ll.idx));
    }

    // Flame-lock mane clumps (bake curved multi-ribbon geometry directly into static 3D clump mesh!)
    function bakeManeClumpMesh(isHead) {
      // Exact lock curves from 58_dlook.js lockGeo(), expanded into lush crossed 3D flame ribbons!
      const pos = [], nor = [], uv = [], idx = [];
      const r = (seed => { let s = seed >>> 0; return () => { s = (s + 0x6D2B79F5) | 0; let t = Math.imul(s ^ s >>> 15, 1 | s); t = t + Math.imul(t ^ t >>> 7, 61 | t) ^ t; return ((t ^ t >>> 14) >>> 0) / 4294967296; }; })(isHead ? 5121 : 977);
      const specs = isHead
        ? [[12, 1.00, 0.22, 0.00, 0.00, 0.30, 0.90, 0.10, 0.10, -1.6, 0.52],
           [10, 0.82, 0.17, 0.22, -0.06, 0.34, 1.10, 0.45, -0.16, -2.0, 0.50],
           [10, 0.68, 0.15, -0.20, 0.05, 0.28, 1.00, 0.70, 0.18, -1.3, 0.48],
           [9,  0.90, 0.10, 0.08, 0.10, 0.42, 1.30, 0.25, -0.22, -1.9, 0.55]]
        : [[10, 1.00, 0.24, 0.00, 0.00, 0.26, 0.90, 0.10, 0.08, -1.6, 0.52],
           [8,  0.76, 0.17, 0.20, -0.05, 0.32, 1.10, 0.50, -0.16, -2.0, 0.50],
           [8,  0.86, 0.12, -0.16, 0.06, 0.40, 1.25, 0.80, 0.20, -1.8, 0.55]];
      for (const [seg, len, hw0, ox, oz, sA, sF, sP, sd, curl, tc] of specs) {
        // Sweep bent flame curve curving back toward +Z (comb direction) with curled tip
        const pts = [];
        let x = ox, y = 0, z = oz;
        for (let i = 0; i <= seg; i++) {
          const t = i / seg;
          const bend = 0.78 * (1 - Math.exp(-3.4 * t));
          const th = sA * Math.sin(Math.PI * 2 * (sF * t + sP)) * Math.min(1, t / 0.22) + curl * Math.pow(Math.max(0, (t - tc) / (1 - tc)), 1.35);
          const ps = sd * Math.sin(Math.PI * 2 * (0.85 * t + sP * 1.7 + 0.2)) * Math.min(1, t / 0.3);
          const dx = Math.sin(ps) * 0.4;
          const dy = Math.cos(bend) * Math.cos(th * 0.35);
          const dz = Math.sin(bend) + Math.sin(th * 0.25) * 0.3;
          const dl = Math.hypot(dx, dy, dz) || 1;
          if (i > 0) { const st = len / seg; x += dx / dl * st; y += dy / dl * st; z += dz / dl * st; }
          pts.push([x, y, z, t]);
        }
        // Two crossed planes per lock so it looks lush & volumetric from EVERY 3D VR angle!
        for (const angle of [0, Math.PI * 0.48]) {
          const baseV = pos.length / 3;
          const ca = Math.cos(angle), sa = Math.sin(angle);
          for (let i = 0; i <= seg; i++) {
            const [cx, cy, cz, t] = pts[i];
            const hw = hw0 * (0.35 + 0.65 * Math.sin(Math.min(1, t / 0.25) * Math.PI * 0.5)) * Math.pow(Math.max(0, 1 - t), 0.55);
            const sx = ca, sy = sa * 0.7, sz = -sa * 0.7;
            const nx = -sa, ny = ca * 0.7, nz = ca * 0.7;
            pos.push(cx - sx * hw, cy - sy * hw, cz - sz * hw); nor.push(nx, ny, nz); uv.push(0, t);
            pos.push(cx + sx * hw, cy + sy * hw, cz + sz * hw); nor.push(nx, ny, nz); uv.push(1, t);
            if (i < seg) {
              const a = baseV + i * 2, b = a + 2;
              idx.push(a, a + 1, b, a + 1, b + 1, b);
            }
          }
        }
      }
      return encodeCMesh(new Float32Array(pos), new Float32Array(nor), new Float32Array(uv), new Uint32Array(idx));
    }
    await saveBin('meshes/dragon_mane_head.cmesh', bakeManeClumpMesh(true));
    await saveBin('meshes/dragon_mane_body.cmesh', bakeManeClumpMesh(false));

    // Export head ruff & jaw beard exact instance transforms!
    function extractInstList(instMesh, extraOffset = null) {
      const list = [], m = new THREE.Matrix4(), p = new THREE.Vector3(), q = new THREE.Quaternion(), s = new THREE.Vector3();
      for (let i = 0; i < instMesh.count; i++) {
        instMesh.getMatrixAt(i, m);
        m.decompose(p, q, s);
        if (extraOffset) p.add(extraOffset);
        q.normalize();
        list.push([p.x, p.y, p.z, q.x, q.y, q.z, q.w, s.x, s.y, s.z]);
      }
      return list;
    }
    await saveBin('meshes/dragon_head_mane.cinst', encodeCInst(extractInstList(rCh[9])));
    await saveBin('meshes/dragon_jaw_mane.cinst', encodeCInst(extractInstList(rJawCh[3], jawOff)));

    // =========================================================================
    // PHASE 4: 1K DRAGON EYES, ANTLERS, FRILLS, MANE TEXTURES (RED & WHITE)
    // =========================================================================
    await log('Phase 4: Baking 1024x1024 dragon eyes, antlers, jaw frills & mane locks...');
    // Eyes: equirectangular texture wrapped around sphere (front pole at +Z -> u=0.5, v=0.5!)
    async function bakeEyeTex(palName, pal) {
      const mat = new THREE.ShaderMaterial({
        uniforms: {
          uEye0: { value: new THREE.Vector3(...pal.eye[0]) },
          uEye1: { value: new THREE.Vector3(...pal.eye[1]) },
          uEye2: { value: new THREE.Vector3(...pal.eyeRing) },
          uSclera: { value: new THREE.Vector3(...pal.sclera) },
        },
        vertexShader: VS_QUAD,
        fragmentShader: `
          varying vec2 vUv; uniform vec3 uEye0, uEye1, uEye2, uSclera;
          ${M.GLSL_NOISE}
          void main() {
            // Map equirectangular sphere UV to unit normal n where front (+Z) is at (0.5, 0.5)
            float phi = (vUv.x - 0.5) * 6.2831853;
            float th = (vUv.y - 0.5) * 3.14159265;
            vec3 n = vec3(cos(th) * sin(phi), sin(th), cos(th) * cos(phi));
            vec2 ip = n.xy;
            float r = length(ip) / 0.66, a = atan(ip.y, ip.x);
            float fib = mix(0.5 + 0.5 * sin(a * 31.0 + 2.5 * sin(a * 5.0 + r * 4.0)), vnoise(vec2(a * 14.0, r * 3.0)), 0.5);
            vec3 iris = mix(uEye1, uEye0, smoothstep(0.18, 0.92, r)) * (0.55 + 0.85 * fib);
            iris = mix(iris, uEye2, (1.0 - smoothstep(0.0, 0.15, abs(r - 0.36))) * 0.55);
            iris *= 1.0 - 0.88 * smoothstep(0.78, 1.0, r);
            float py = ip.y / 0.52;
            float hw = 0.068 * sqrt(max(0.0, 1.0 - py * py));
            float pup = (1.0 - smoothstep(hw, hw + 0.025, abs(ip.x))) * step(abs(py), 1.0);
            float isIris = (1.0 - smoothstep(0.96, 1.04, r)) * step(0.1, n.z);
            vec3 c = mix(uSclera * (0.55 + 0.6 * vnoise(n.xy * 9.0)), iris, isIris) * (1.0 - pup);
            // Subtle crisp catchlight highlight
            float glint = smoothstep(0.09, 0.03, length(ip - vec2(0.18, 0.18))) * isIris;
            c += vec3(1.0, 0.95, 0.85) * glint * 1.1;
            gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
          }`,
        depthTest: false, depthWrite: false,
      });
      await renderMatToPng(`textures/dragon_eye_${palName}.png`, mat, 1024, 512, true);
    }
    await bakeEyeTex('red', M.DragonLook.PAL.red);
    await bakeEyeTex('white', M.DragonLook.PAL.white);

    // Antlers albedo & ringed-fluted normal
    async function bakeAntlerTex(palName, pal) {
      const mat = new THREE.ShaderMaterial({
        uniforms: { uH0: { value: new THREE.Vector3(...pal.horn0) }, uH1: { value: new THREE.Vector3(...pal.horn1) } },
        vertexShader: VS_QUAD,
        fragmentShader: `
          varying vec2 vUv; uniform vec3 uH0, uH1;
          void main() {
            float a = vUv.y * 6.2832;
            float rings = sin(vUv.x * 28.0 + 1.3 * sin(a * 2.0) + 0.8 * sin(vUv.x * 8.0));
            float flute = sin(a * 7.0 + vUv.x * 3.0);
            vec3 c = mix(uH0, uH1, smoothstep(0.05, 0.92, vUv.x)) * (0.92 + 0.07 * rings + 0.04 * flute);
            gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
          }`,
        depthTest: false, depthWrite: false,
      });
      await renderMatToPng(`textures/dragon_antler_${palName}_albedo.png`, mat, 1024, 512, true);
    }
    await bakeAntlerTex('red', M.DragonLook.PAL.red);
    await bakeAntlerTex('white', M.DragonLook.PAL.white);
    await renderMatToPng('textures/dragon_antler_normal.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv;
        void main() {
          float a = vUv.y * 6.2832;
          float dr = cos(vUv.x * 28.0 + 1.3 * sin(a * 2.0) + 0.8 * sin(vUv.x * 8.0)) * 0.45;
          float df = cos(a * 7.0 + vUv.x * 3.0) * 0.35;
          vec3 n = normalize(vec3(-dr, -df, 1.0));
          gl_FragColor = vec4(n * 0.5 + 0.5, 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 512, true);

    // Frills (RGBA alpha-masked ribbed fin membrane)
    async function bakeFrillTex(palName, pal) {
      const mat = new THREE.ShaderMaterial({
        uniforms: {
          uF0: { value: new THREE.Vector3(...pal.frill[0]) },
          uF1: { value: new THREE.Vector3(...pal.frill[1]) },
          uF2: { value: new THREE.Vector3(...pal.frill[2]) },
        },
        vertexShader: VS_QUAD,
        fragmentShader: `
          varying vec2 vUv; uniform vec3 uF0, uF1, uF2;
          void main() {
            float t = vUv.y;
            float hn = pow(sin(3.14159265 * pow(clamp(t, 0.0, 1.0), 0.62)), 0.8) * (1.0 - 0.15 * t) + 0.024;
            float un = (vUv.x * 2.0 - 1.0) / max(hn, 0.02);
            float u = abs(un), rx = un * 3.0 + 0.5;
            float d = abs(fract(rx) - 0.5) * 2.0;
            float ray = 1.0 - smoothstep(0.10, 0.46, d);
            float rib = 1.0 - smoothstep(0.0, 0.16, u);
            float edge = 1.0 - 0.28 * (1.0 - ray) * smoothstep(0.15, 0.9, t);
            float a = 1.0 - smoothstep(edge - 0.06, edge + 0.02, u);
            vec3 c = mix(uF0, uF1, smoothstep(0.0, 0.6, t));
            c = mix(c, uF2, clamp(0.75 * smoothstep(0.55, 1.0, t) + 0.40 * rib, 0.0, 1.0));
            c *= 0.48 + 0.52 * ray + 0.30 * rib;
            gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), a);
          }`,
        depthTest: false, depthWrite: false,
      });
      await renderMatToPng(`textures/dragon_frill_${palName}.png`, mat, 1024, 1024, true);
    }
    await bakeFrillTex('red', M.DragonLook.PAL.red);
    await bakeFrillTex('white', M.DragonLook.PAL.white);

    // Mane lock (RGBA alpha-masked combed multi-strand flame hair)
    async function bakeManeTex(palName, pal) {
      const mat = new THREE.ShaderMaterial({
        uniforms: {
          uM0: { value: new THREE.Vector3(...pal.mane[0]) },
          uM1: { value: new THREE.Vector3(...pal.mane[1]) },
          uM2: { value: new THREE.Vector3(...pal.mane[2]) },
        },
        vertexShader: VS_QUAD,
        fragmentShader: `
          varying vec2 vUv; uniform vec3 uM0, uM1, uM2;
          ${M.GLSL_NOISE}
          void main() {
            float t = vUv.y, u = vUv.x * 2.0 - 1.0, au = abs(u);
            float su = u * 4.5 + 0.35 * sin(u * 5.0 + 1.2) + 0.42 * sin(t * 4.3 + 2.1) * (0.35 + 0.65 * t);
            float sid = floor(su), sf = fract(su) - 0.5;
            float h1 = hash11(sid * 1.31 + 17.3);
            float gap = smoothstep(0.24, 0.50, abs(sf)) * (0.55 + 0.45 * h1);
            float sn = 0.5 + 0.5 * sin(u * 7.0 + 1.5 * sin(t * 2.5));
            float fn = 0.5 + 0.5 * sin(u * 36.0 + 2.0 * sin(t * 6.0 + u * 5.0));
            vec3 c = mix(uM0, uM1, smoothstep(0.0, 0.32, t));
            c = mix(c, uM2, smoothstep(0.48, 1.0, t));
            c *= (0.76 + 0.28 * (sn - 0.5) + 0.28 * (h1 - 0.5) + 0.14 * (fn - 0.5)) * (1.0 - 0.35 * gap) * (1.0 - 0.18 * au * au);
            float notch = 0.5 + 0.35 * sin(t * 19.0 + (u > 0.0 ? 0.0 : 2.3)) + 0.15 * sin(t * 43.0);
            float edge = 1.0 - (0.06 + 0.36 * smoothstep(0.18, 1.0, t)) * notch;
            float te = 1.0 - 0.34 * h1 * h1;
            float cut = max(smoothstep(te - 0.08, te, t), gap * smoothstep(0.40, 0.90, t));
            float a = (1.0 - smoothstep(edge - 0.10, edge, au)) * (1.0 - cut) * smoothstep(0.0, 0.06, t);
            gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), a);
          }`,
        depthTest: false, depthWrite: false,
      });
      await renderMatToPng(`textures/dragon_mane_${palName}.png`, mat, 1024, 1024, true);
    }
    await bakeManeTex('red', M.DragonLook.PAL.red);
    await bakeManeTex('white', M.DragonLook.PAL.white);

    // Export EXACT 15Hz Full-Body Choreography Tracks (.canm) for Red & White Loong!
    // Captures 100% original spire seating, gaze, impulses, clashes, breath, legs & rift gating!
    await log('Phase 4b: Baking 15Hz exact full-body animation tracks (.canm) for Red & White Loong...');
    function bakeDragonAnim(d, fps = 15, nKnots = 48) {
      const dur = M.Film.DUR;
      const nFrames = Math.round(dur * fps) + 1;
      const frameBytes = 208 + nKnots * 16; // head+state+4legs (208B) + knots (nKnots * 16B)
      const buf = new ArrayBuffer(32 + nFrames * frameBytes);
      const dv = new DataView(buf);
      dv.setUint8(0, 67); dv.setUint8(1, 65); dv.setUint8(2, 78); dv.setUint8(3, 77); // CANM
      dv.setUint32(4, 1, true);
      dv.setUint32(8, nFrames, true);
      dv.setUint32(12, nKnots, true);
      dv.setFloat32(16, fps, true);
      dv.setFloat32(20, d.LEN, true);
      dv.setFloat32(24, d.RMAX, true);
      dv.setFloat32(28, d.K, true);

      const headG = d.look.head.group;
      const legMeshes = d.meshes.filter(m => m.isMesh && m.material === d.look.leg.mat);
      const pTmp = new THREE.Vector3(), qTmp = new THREE.Quaternion(), sTmp = new THREE.Vector3();
      const headScaleTmp = new THREE.Vector3();
      const v0 = new THREE.Vector3(), vT = new THREE.Vector3(), vN = new THREE.Vector3(), vB = new THREE.Vector3();
      const GT = 18;
      let o = 32;
      for (let fi = 0; fi < nFrames; fi++) {
        const t = Math.min(fi / fps, dur);
        M.Film.camAt(t, G.camera.position);
        d.update(t);
        const st = d.st;
        // Head world pos/quat/scale + mouth world pos
        headG.matrixWorld.decompose(pTmp, qTmp, headScaleTmp);
        qTmp.normalize();
        const hs = headG.visible ? headScaleTmp.x : 0.0;
        dv.setFloat32(o, pTmp.x, true); dv.setFloat32(o + 4, pTmp.y, true); dv.setFloat32(o + 8, pTmp.z, true);
        dv.setFloat32(o + 12, qTmp.x, true); dv.setFloat32(o + 16, qTmp.y, true); dv.setFloat32(o + 20, qTmp.z, true); dv.setFloat32(o + 24, qTmp.w, true);
        dv.setFloat32(o + 28, hs, true);
        dv.setFloat32(o + 32, st.mouth.x, true); dv.setFloat32(o + 36, st.mouth.y, true); dv.setFloat32(o + 40, st.mouth.z, true);
        o += 44;
        // State (9 floats = 36B)
        const stateVals = [st.jaw || 0, st.roar || 0, st.charge || 0, st.breath || 0, st.glow || 0, st.lid || 0, st.reach || 0, st.vis || 0, st.speed || 0];
        for (let k = 0; k < 9; k++) { dv.setFloat32(o, stateVals[k], true); o += 4; }
        // 4 Legs (4 * 32B = 128B)
        for (let li = 0; li < 4; li++) {
          const lm = legMeshes[li];
          if (lm) {
            lm.matrix.decompose(pTmp, qTmp, sTmp);
            qTmp.normalize();
            const ls = st.vis > 0.001 ? sTmp.x : 0.0;
            dv.setFloat32(o, pTmp.x, true); dv.setFloat32(o + 4, pTmp.y, true); dv.setFloat32(o + 8, pTmp.z, true);
            dv.setFloat32(o + 12, qTmp.x, true); dv.setFloat32(o + 16, qTmp.y, true); dv.setFloat32(o + 20, qTmp.z, true); dv.setFloat32(o + 24, qTmp.w, true);
            dv.setFloat32(o + 28, ls, true);
          } else {
            for (let z = 0; z < 32; z += 4) dv.setFloat32(o + z, 0, true);
          }
          o += 32;
        }
        // Spine knots (nKnots * 16B: cx,cy,cz as f32; nx,ny,nz as i8; radius as u8 [0..5m])
        const gated = st.s - d.LEN < d.sIn + GT || st.s + 12 > d.sOut - GT;
        const breath = 1 + 0.018 * Math.sin(t * 1.3 + (d.cfg.phase || 0)) + 0.05 * (st.charge || 0);
        const swl = d.cfg.swell && d.cfg.swellOn(t) > 0;
        const kA = 172 / d.LEN;
        for (let ki = 0; ki < nKnots; ki++) {
          const a = (ki / (nKnots - 1)) * d.LEN;
          d.frameAt(a, v0, vT, vN, vB);
          const an = a * kA;
          const r = d.RMAX * d.rProf(a) * (an > 8 && an < 60 ? breath : 1) * (swl ? d.cfg.swell(t, a) : 1) * (gated ? d.gateOf(a) : 1);
          dv.setFloat32(o, v0.x, true); dv.setFloat32(o + 4, v0.y, true); dv.setFloat32(o + 8, v0.z, true);
          dv.setInt8(o + 12, Math.max(-127, Math.min(127, Math.round(vN.x * 127))));
          dv.setInt8(o + 13, Math.max(-127, Math.min(127, Math.round(vN.y * 127))));
          dv.setInt8(o + 14, Math.max(-127, Math.min(127, Math.round(vN.z * 127))));
          dv.setUint8(o + 15, Math.max(0, Math.min(255, Math.round((r / 5.5) * 255))));
          o += 16;
        }
      }
      return buf;
    }
    await saveBin('meshes/dragon_anim_red.canm', bakeDragonAnim(M.Dragon.red, 15, 48));
    await saveBin('meshes/dragon_anim_white.canm', bakeDragonAnim(M.Dragon.white, 15, 48));
    frame(4.0); // restore clean dusk opening state

    // Export film camera/pearl samples + anchors + rock main spire metadata
    const filmSamples = { dt: 0.25, cam: [], look: [], pearl: [] };
    const tv1 = new THREE.Vector3();
    for (let i = 0; i <= M.Film.DUR / 0.25; i++) {
      const t = i * 0.25;
      M.Film.camAt(t, tv1); filmSamples.cam.push(+tv1.x.toFixed(3), +tv1.y.toFixed(3), +tv1.z.toFixed(3));
      M.Film.lookAt(t, tv1); filmSamples.look.push(+tv1.x.toFixed(3), +tv1.y.toFixed(3), +tv1.z.toFixed(3));
      M.Film.pearlAt(t, tv1); filmSamples.pearl.push(+tv1.x.toFixed(3), +tv1.y.toFixed(3), +tv1.z.toFixed(3));
    }
    const anchors = {};
    for (const k of ['rift', 'clash1', 'boltHit', 'clash2', 'splash', 'exitR', 'exitW']) {
      const v = M.Film.A[k]; anchors[k] = [+v.x.toFixed(3), +v.y.toFixed(3), +v.z.toFixed(3)];
    }
    await saveJson('meshes/dragon_rails.json', {
      film: filmSamples,
      anchors,
      rockMain: M.Rock.L.main,
      strikes: M.Film.STRIKES,
    });

    // =========================================================================
    // PHASE 5: ZHANGJIAJIE KARST ROCK MESHES + 2048x2048 BEDDED LIMESTONE MAPS
    // =========================================================================
    await log('Phase 5: Baking 2048x2048 Zhangjiajie limestone PBR maps & valley rock meshes...');
    // Bake limestone albedo + tangent normal + roughness directly from Tex.flute + Tex.weath + Tex.weathC!
    await renderMatToPng('textures/rock_albedo.png', new THREE.ShaderMaterial({
      uniforms: { tFlute: { value: M.Tex.flute }, tWeath: { value: M.Tex.weath }, tWeathC: { value: M.Tex.weathC } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; uniform sampler2D tFlute, tWeath, tWeathC;
        void main() {
          vec4 f = texture2D(tFlute, vUv);
          vec4 w = texture2D(tWeath, vUv);
          vec4 wc = texture2D(tWeathC, vUv);
          // Zhangjiajie warm buff-grey limestone with dark rain stains, ochre rust & pale lichen scars
          vec3 base = vec3(0.42, 0.37, 0.32) * (0.72 + 0.52 * f.b) * (0.78 + 0.44 * f.a);
          base = mix(base, vec3(0.56, 0.36, 0.20), clamp(w.g * 0.55 + wc.g * 0.35, 0.0, 0.75));
          base = mix(base, vec3(0.58, 0.56, 0.50), clamp(w.b * 0.45 + wc.b * 0.30, 0.0, 0.65));
          base *= mix(1.0, 0.32, clamp(w.r * 0.65 + wc.r * 0.45, 0.0, 0.82));
          base *= mix(0.28, 1.0, w.a);
          gl_FragColor = vec4(pow(clamp(base, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 2048, 2048, true);

    await renderMatToPng('textures/rock_normal.png', new THREE.ShaderMaterial({
      uniforms: { tFlute: { value: M.Tex.flute } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; uniform sampler2D tFlute;
        void main() {
          vec4 f = texture2D(tFlute, vUv);
          vec2 g = (f.rg - 0.5) * 2.2;
          vec3 n = normalize(vec3(-g.x, -g.y, 1.0));
          gl_FragColor = vec4(n * 0.5 + 0.5, 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 2048, 2048, true);

    await renderMatToPng('textures/rock_roughness.png', new THREE.ShaderMaterial({
      uniforms: { tWeath: { value: M.Tex.weath }, tFlute: { value: M.Tex.flute } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; uniform sampler2D tWeath, tFlute;
        void main() {
          vec4 w = texture2D(tWeath, vUv), f = texture2D(tFlute, vUv);
          float r = clamp(0.92 - 0.14 * f.b - 0.22 * w.r, 0.45, 0.96);
          gl_FragColor = vec4(vec3(r), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    await renderMatToPng('textures/rock_moss_albedo.png', new THREE.ShaderMaterial({
      uniforms: { tRock: { value: M.Tex.rock } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; uniform sampler2D tRock;
        ${M.GLSL_NOISE}
        void main() {
          vec4 r = texture2D(tRock, vUv * 2.0);
          float n = fbm2(vUv * 8.0 + 3.1);
          float fall = smoothstep(0.52, 0.72, fbm2(vUv * 12.0 + 11.7));
          vec3 moss = mix(vec3(0.08, 0.16, 0.045), vec3(0.20, 0.27, 0.065), n);
          vec3 soil = vec3(0.24, 0.19, 0.14) * (0.75 + 0.45 * r.b);
          vec3 leaf = vec3(0.55, 0.16, 0.04); // fallen autumn leaves on mossy ground
          vec3 c = mix(soil, moss, smoothstep(0.28, 0.62, n + 0.18)) * (0.75 + 0.45 * r.a);
          c = mix(c, leaf, fall * 0.42);
          gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    // Split Rock mesh cleanly into cliff faces (rock_cliff.cmesh) vs grassy/mossy flat tops (rock_moss.cmesh)
    let rockMesh = null;
    scene.traverse(o => { if (o.isMesh && o.material === M.Rock.mat) rockMesh = o; });
    if (!rockMesh) throw new Error('Rock mesh not found');
    {
      const g = rockMesh.geometry;
      const pA = g.attributes.position, nA = g.attributes.normal, ix = g.index.array;
      const buildRockSub = (wantMoss) => {
        const pos = [], nor = [], uv = [], idx = [], map = new Int32Array(pA.count).fill(-1);
        for (let k = 0; k < ix.length; k += 3) {
          const a = ix[k], b = ix[k + 1], c = ix[k + 2];
          const ny = (nA.getY(a) + nA.getY(b) + nA.getY(c)) / 3;
          const py = (pA.getY(a) + pA.getY(b) + pA.getY(c)) / 3;
          const isMoss = ny > 0.62 && py > 1.5;
          if (isMoss !== wantMoss) continue;
          for (const vi of [a, b, c]) {
            let ni = map[vi];
            if (ni < 0) {
              ni = pos.length / 3; map[vi] = ni;
              const x = pA.getX(vi), y = pA.getY(vi), z = pA.getZ(vi);
              const nx = nA.getX(vi), nny = nA.getY(vi), nz = nA.getZ(vi);
              pos.push(x, y, z); nor.push(nx, nny, nz);
              if (wantMoss) {
                uv.push(x * 0.08, z * 0.08);
              } else {
                // World-aligned limestone beds: horizontal around -> u (tile=10m), vertical height -> v (tile=14m)
                const uCoord = (Math.abs(nx) > Math.abs(nz)) ? z : x;
                uv.push(uCoord / 10.0, y / 14.0);
              }
            }
            idx.push(ni);
          }
        }
        const pa = new Float32Array(pos), na = new Float32Array(nor), ua = new Float32Array(uv), ia = new Uint32Array(idx);
        const ta = computeTangents(pa, na, ua, ia);
        return encodeCMesh(pa, na, ua, ia, ta);
      };
      await saveBin('meshes/rock_cliff.cmesh', buildRockSub(false));
      await saveBin('meshes/rock_moss.cmesh', buildRockSub(true));
    }

    // =========================================================================
    // PHASE 6: 1:1 CHINESE ARCHITECTURE MESHES + 1K PBR MAPS + 赤龍 PLAQUE
    // =========================================================================
    await log('Phase 6: Exporting 1:1 Chinese temple architecture, lanterns & 赤龍 plaque...');
    const byName = {};
    scene.traverse(o => { if (o.name) byName[o.name] = o; });

    // Split archTim cleanly by vertex paint color into crimson lacquer, jade/blue dougong frieze, gold trim, and dark eaves timber
    {
      const tim = byName['archTim'].geometry;
      const pA = tim.attributes.position, nA = tim.attributes.normal, uA = tim.attributes.uv;
      const cA = tim.attributes.aC, xA = tim.attributes.aX, ix = tim.index.array;
      const buckets = { crimson: [], jade: [], gold: [], dark: [] };
      for (let k = 0; k < ix.length; k += 3) {
        const i0 = ix[k];
        const r = cA.getX(i0), g = cA.getY(i0), b = cA.getZ(i0); // normalized 0..1 (gamma 2)
        const kind = Math.round(xA.getY(i0) * 255);
        let cat = 'crimson';
        if (r > 0.72 && g > 0.56 && b < 0.45) cat = 'gold';
        else if ((g > r * 1.05 && g > 0.20) || (b > r * 1.15 && b > 0.22)) cat = 'jade';
        else if (r < 0.34 && g < 0.26 && b < 0.24) cat = 'dark';
        else if (r > g * 1.35) cat = 'crimson';
        else cat = 'dark';
        buckets[cat].push(ix[k], ix[k + 1], ix[k + 2]);
      }
      for (const [cat, triIdx] of Object.entries(buckets)) {
        const pos = [], nor = [], uv = [], idx = [], map = new Int32Array(pA.count).fill(-1);
        for (let k = 0; k < triIdx.length; k++) {
          const vi = triIdx[k];
          let ni = map[vi];
          if (ni < 0) {
            ni = pos.length / 3; map[vi] = ni;
            pos.push(pA.getX(vi), pA.getY(vi), pA.getZ(vi));
            nor.push(nA.getX(vi), nA.getY(vi), nA.getZ(vi));
            uv.push(uA.getX(vi) * 0.5, uA.getY(vi) * 0.5);
          }
          idx.push(ni);
        }
        const pa = new Float32Array(pos), na = new Float32Array(nor), ua = new Float32Array(uv), ia = new Uint32Array(idx);
        const ta = computeTangents(pa, na, ua, ia);
        await saveBin(`meshes/arch_${cat}.cmesh`, encodeCMesh(pa, na, ua, ia, ta));
      }
    }

    // Export archRoof, archStone, archPaper, archCord, archCloth, archPlaque, archLanterns
    for (const [key, fname, uvScale] of [
      ['archRoof', 'meshes/arch_roof.cmesh', 0.4],
      ['archStone', 'meshes/arch_stone.cmesh', 0.25],
      ['archPaper', 'meshes/arch_paper.cmesh', 1.0],
      ['archCord', 'meshes/arch_cord.cmesh', 1.0],
    ]) {
      const a = geoToArrays(byName[key].geometry);
      for (let i = 0; i < a.uv.length; i++) a.uv[i] *= uvScale;
      const ta = computeTangents(a.pos, a.nor, a.uv, a.idx);
      await saveBin(fname, encodeCMesh(a.pos, a.nor, a.uv, a.idx, ta));
    }

    // archCloth (banners, pennants & bunting — static rest pose with proper pennant spread & breeze!)
    {
      const g = byName['archCloth'].geometry;
      const pA = g.attributes.position, sA = g.attributes.aS, kA = g.attributes.aK, uA = g.attributes.aU;
      const nv = pA.count, pos = new Float32Array(nv * 3), uv = new Float32Array(nv * 2);
      for (let i = 0; i < nv; i++) {
        let x = pA.getX(i), y = pA.getY(i), z = pA.getZ(i);
        const sd = sA ? sA.getX(i) : 0, w = sA ? sA.getY(i) : 0;
        const kind = kA ? Math.round(kA.getW(i)) : 0;
        const u = uA ? uA.getX(i) : 0, v = uA ? uA.getY(i) : 0;
        if (kind === 1) {
          // Flagpole pennant: expand width w perpendicular to breeze and stream gently out
          x += sd * 0.28 + w * 0.65;
          y += sd * 0.14;
          z += sd * 0.18 - w * 0.76 + v * 0.22 * Math.sin(v * 7.0 + x * 0.5);
        } else {
          const flutter = v * 0.30 * Math.sin(v * 6.0 + x * 0.5);
          x += flutter * 0.3; z += flutter;
        }
        pos[i * 3] = x; pos[i * 3 + 1] = y; pos[i * 3 + 2] = z;
        uv[i * 2] = u; uv[i * 2 + 1] = v;
      }
      const gTmp = new THREE.BufferGeometry();
      gTmp.setAttribute('position', new THREE.BufferAttribute(pos, 3));
      gTmp.setIndex(g.index.clone());
      gTmp.computeVertexNormals();
      const nor = new Float32Array(gTmp.attributes.normal.array);
      const ix = Uint32Array.from(g.index.array);
      await saveBin('meshes/arch_cloth.cmesh', encodeCMesh(pos, nor, uv, ix));
    }

    // Imperial gold-and-crimson brocade silk banner texture
    await renderMatToPng('textures/arch_cloth_albedo.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float border = max(smoothstep(0.41, 0.45, abs(vUv.x - 0.5)), smoothstep(0.45, 0.48, abs(vUv.y - 0.5)));
          float weave = 0.90 + 0.10 * sin(vUv.x * 160.0) * sin(vUv.y * 160.0);
          float cloud = smoothstep(0.45, 0.65, fbm2(vec2(vUv.x * 5.0, vUv.y * 12.0)));
          vec3 gold = vec3(0.84, 0.54, 0.10) * (0.90 + 0.20 * cloud);
          vec3 crimson = vec3(0.54, 0.055, 0.035);
          vec3 c = mix(gold, crimson, border) * weave;
          gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 1024, true);

    // archPlaque (baked directly in world space!)
    {
      const pm = byName['archPlaque'];
      pm.updateMatrixWorld(true);
      const a = geoToArrays(pm.geometry, pm.matrixWorld);
      await saveBin('meshes/arch_plaque.cmesh', encodeCMesh(a.pos, a.nor, a.uv, a.idx));
    }

    // archLanterns (single lantern mesh + 105 world instance transforms!)
    {
      const im = byName['archLanterns'];
      const a = geoToArrays(im.geometry);
      await saveBin('meshes/arch_lantern.cmesh', encodeCMesh(a.pos, a.nor, a.uv, a.idx));
      await saveBin('meshes/arch_lanterns.cinst', encodeCInst(extractInstList(im)));
    }

    // Bake crisp Architecture PBR textures
    // 1) Ultra-crisp 1024x512 Gold Calligraphy 「赤龍」 Plaque!
    {
      const cv = document.createElement('canvas'); cv.width = 1024; cv.height = 512;
      const ctx = cv.getContext('2d');
      ctx.fillStyle = '#0d0907'; ctx.fillRect(0, 0, 1024, 512);
      // Gilded inner border frame
      ctx.strokeStyle = '#d4a03e'; ctx.lineWidth = 14; ctx.strokeRect(24, 24, 976, 464);
      ctx.strokeStyle = '#7e551a'; ctx.lineWidth = 4; ctx.strokeRect(42, 42, 940, 428);
      // Gold calligraphy
      const grd = ctx.createLinearGradient(0, 90, 0, 420);
      grd.addColorStop(0, '#ffe394'); grd.addColorStop(0.5, '#f0ba4e'); grd.addColorStop(1, '#c48324');
      ctx.fillStyle = grd;
      ctx.shadowColor = 'rgba(255,190,70,0.45)'; ctx.shadowBlur = 18;
      ctx.font = '700 340px "Songti SC","STSong","Noto Serif SC",Georgia,serif';
      ctx.textAlign = 'center'; ctx.textBaseline = 'middle';
      ctx.fillText('赤', 295, 268);
      ctx.fillText('龍', 729, 268);
      ctx.shadowBlur = 0;
      // Subtle weathered wood grain lines
      for (let i = 0; i < 600; i++) {
        ctx.fillStyle = `rgba(15,10,8,${0.08 + (i % 5) * 0.03})`;
        ctx.fillRect((i * 197) % 1024, (i * 83) % 512, 18 + (i % 40), 2);
      }
      await saveCanvasPng('textures/arch_plaque.png', cv);
    }

    // 2) Wood/lacquer, Jade Dougong, Glazed Roof Tiles, Cut Stone, Paper Window, Silk Lantern, Golden Banner
    await renderMatToPng('textures/arch_crimson_albedo.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float gr = fbm2(vec2(vUv.x * 6.0, vUv.y * 42.0));
          float wear = smoothstep(0.65, 0.85, fbm2(vUv * 10.0 + 4.1));
          vec3 c = mix(vec3(0.42, 0.055, 0.035), vec3(0.58, 0.095, 0.050), gr);
          c = mix(c, vec3(0.24, 0.14, 0.08), wear * 0.35);
          gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    await renderMatToPng('textures/arch_jade_albedo.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float gr = fbm2(vec2(vUv.x * 8.0, vUv.y * 28.0));
          float stripe = smoothstep(0.45, 0.55, abs(fract(vUv.y * 4.0) - 0.5) * 2.0);
          vec3 jade = mix(vec3(0.06, 0.28, 0.22), vec3(0.10, 0.38, 0.30), gr);
          vec3 gold = vec3(0.75, 0.56, 0.18);
          vec3 c = mix(jade, gold, smoothstep(0.86, 0.94, abs(sin(vUv.y * 12.566))) * 0.55) * (0.85 + 0.25 * stripe);
          gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    await renderMatToPng('textures/arch_wood_normal.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float h0 = fbm2(vec2(vUv.x * 8.0, vUv.y * 48.0));
          float hx = fbm2(vec2((vUv.x + 0.002) * 8.0, vUv.y * 48.0)) - h0;
          float hy = fbm2(vec2(vUv.x * 8.0, (vUv.y + 0.002) * 48.0)) - h0;
          vec3 n = normalize(vec3(-hx * 12.0, -hy * 12.0, 1.0));
          gl_FragColor = vec4(n * 0.5 + 0.5, 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    await renderMatToPng('textures/arch_roof_albedo.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float rib = 0.5 + 0.5 * cos(vUv.x * 6.28318 * 14.0);
          float row = fract(vUv.y * 10.0);
          float lip = smoothstep(0.0, 0.14, row) * (1.0 - smoothstep(0.90, 1.0, row));
          float moss = smoothstep(0.68, 0.86, fbm2(vUv * 9.0 + 2.3));
          vec3 c = mix(vec3(0.09, 0.08, 0.09), vec3(0.24, 0.17, 0.14), rib * 0.65 + 0.35 * lip);
          c = mix(c, vec3(0.14, 0.20, 0.09), moss * 0.28);
          gl_FragColor = vec4(pow(c, vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    await renderMatToPng('textures/arch_roof_normal.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv;
        void main() {
          float dx = -sin(vUv.x * 6.28318 * 14.0) * 0.85;
          float row = fract(vUv.y * 10.0);
          float dy = (smoothstep(0.0, 0.12, row) - smoothstep(0.88, 1.0, row)) * 0.7;
          vec3 n = normalize(vec3(-dx, -dy, 1.0));
          gl_FragColor = vec4(n * 0.5 + 0.5, 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    await renderMatToPng('textures/arch_stone_albedo.png', new THREE.ShaderMaterial({
      uniforms: { tRock: { value: M.Tex.rock } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; uniform sampler2D tRock; ${M.GLSL_NOISE}
        void main() {
          vec4 r = texture2D(tRock, vUv * 2.0);
          float row = floor(vUv.y * 8.0);
          float bx = fract(vUv.x * 4.0 + mod(row, 2.0) * 0.5), by = fract(vUv.y * 8.0);
          float mortar = smoothstep(0.0, 0.035, bx) * smoothstep(0.0, 0.035, 1.0 - bx) * smoothstep(0.0, 0.06, by) * smoothstep(0.0, 0.06, 1.0 - by);
          float id = hash21(vec2(floor(vUv.x * 4.0 + mod(row, 2.0) * 0.5), row));
          vec3 c = vec3(0.46, 0.43, 0.39) * (0.80 + 0.28 * id) * (0.76 + 0.44 * r.b) * mix(0.42, 1.0, mortar);
          gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    await renderMatToPng('textures/arch_paper_emissive.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float gx = abs(fract(vUv.x * 6.0) - 0.5) * 2.0, gy = abs(fract(vUv.y * 8.0) - 0.5) * 2.0;
          float bar = max(smoothstep(0.84, 0.90, gx), smoothstep(0.84, 0.90, gy));
          float glow = 0.72 + 0.28 * fbm2(vUv * 5.0);
          vec3 paper = vec3(1.0, 0.62, 0.22) * glow;
          vec3 c = mix(paper, vec3(0.10, 0.04, 0.03), bar);
          gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    await renderMatToPng('textures/arch_lantern_albedo.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv;
        void main() {
          float rib = 1.0 - 0.35 * smoothstep(0.75, 1.0, abs(fract(vUv.x * 12.0) - 0.5) * 2.0);
          float vert = 1.0 - 0.45 * smoothstep(0.10, 0.48, abs(vUv.y - 0.5));
          vec3 c = mix(vec3(0.85, 0.14, 0.04), vec3(1.0, 0.68, 0.20), vert * 0.75) * rib;
          gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    // =========================================================================
    // PHASE 7: AUTUMN MAPLES & HUANGSHAN PINES (INSTANCED PROTOTYPES + 1K BOTANICAL ATLASES)
    // =========================================================================
    await log('Phase 7: Exporting autumn maples, cliff pines & 1K botanical leaf textures...');
    // Convert Flora data atlases (R=shade, G=hueShift, B=twig, A=cover) to gorgeous pre-colored RGBA textures!
    async function bakeFloraAtlas(srcTex, rel, kind, hueLo, hueHi) {
      const mat = new THREE.ShaderMaterial({
        uniforms: { tData: { value: srcTex }, uKind: { value: kind }, uLo: { value: hueLo }, uHi: { value: hueHi } },
        vertexShader: VS_QUAD,
        fragmentShader: `
          varying vec2 vUv; uniform sampler2D tData; uniform float uKind, uLo, uHi;
          vec3 flPal(float h, float kind){
            if (kind < 0.5){
              vec3 c = mix(vec3(0.22, 0.015, 0.025), vec3(0.55, 0.024, 0.030), smoothstep(0.0, 0.25, h));
              c = mix(c, vec3(0.78, 0.065, 0.024), smoothstep(0.25, 0.45, h));
              c = mix(c, vec3(0.90, 0.220, 0.026), smoothstep(0.45, 0.62, h));
              c = mix(c, vec3(0.94, 0.500, 0.055), smoothstep(0.62, 0.80, h));
              return mix(c, vec3(0.32, 0.360, 0.050), smoothstep(0.88, 1.0, h));
            }
            vec3 c = mix(vec3(0.04, 0.10, 0.05), vec3(0.09, 0.20, 0.06), smoothstep(0.0, 0.5, h));
            return mix(c, vec3(0.26, 0.34, 0.07), smoothstep(0.5, 1.05, h));
          }
          void main() {
            vec4 d = texture2D(tData, vUv);
            float h = mix(uLo, uHi, d.g);
            vec3 leaf = flPal(h, uKind) * (0.48 + 0.72 * d.r);
            vec3 wood = vec3(0.14, 0.08, 0.05) * (0.6 + 0.6 * d.r);
            vec3 c = mix(leaf, wood, d.b);
            gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), d.a);
          }`,
        depthTest: false, depthWrite: false,
      });
      await renderMatToPng(rel, mat, 1024, 1024, true); // consistent OpenGL/Spatial-SDK top-down PNG -> v=1 at top!
    }
    // Access Flora textures via scene's foliage InstancedMeshes!
    const mapleMeshes = [], pineMeshes = [], mapleTrunks = [], pineTrunks = [];
    let mapleTex = null, pineTex = null;
    scene.traverse(o => {
      if (!o.isInstancedMesh) return;
      const m = o.material;
      const mk = m && m.customProgramCacheKey ? m.customProgramCacheKey() : '';
      if (mk === 'fol' && o.geometry.attributes.position.count >= 2000) {
        mapleMeshes.push(o);
        if (!mapleTex && m.map) mapleTex = m.map;
      } else if (mk === 'folP') {
        pineMeshes.push(o);
        if (!pineTex && m.map) pineTex = m.map;
      } else if (mk === 'bark2' && o.geometry.attributes.position.count >= 60) {
        mapleTrunks.push(o);
      } else if (mk === 'bark2P') {
        pineTrunks.push(o);
      }
    });
    if (mapleTex) {
      await bakeFloraAtlas(mapleTex, 'textures/flora_maple_crimson.png', 0.0, 0.15, 0.58);
      await bakeFloraAtlas(mapleTex, 'textures/flora_maple_gold.png', 0.0, 0.45, 0.82);
    }
    if (pineTex) {
      await bakeFloraAtlas(pineTex, 'textures/flora_pine.png', 2.0, 0.10, 0.92);
    }
    // Single maple leaf for swirling autumn wind particles
    if (M.Flora && M.Flora.T && M.Flora.T.leaf && M.Flora.T.leaf.image) {
      await saveCanvasPng('textures/flora_leaf_single.png', M.Flora.T.leaf.image);
    }
    // Bark texture from Tex.bark
    await renderMatToPng('textures/flora_bark_albedo.png', new THREE.ShaderMaterial({
      uniforms: { tBark: { value: M.Tex.bark } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; uniform sampler2D tBark;
        void main() {
          vec4 b = texture2D(tBark, vUv);
          vec3 c = mix(vec3(0.11, 0.075, 0.055), vec3(0.28, 0.18, 0.12), b.b) * (0.75 + 0.45 * b.a);
          gl_FragColor = vec4(pow(clamp(c, 0.0, 1.0), vec3(1.0 / 2.2)), 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    await renderMatToPng('textures/flora_bark_normal.png', new THREE.ShaderMaterial({
      uniforms: { tBark: { value: M.Tex.bark } },
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; uniform sampler2D tBark;
        void main() {
          vec4 b = texture2D(tBark, vUv);
          vec2 g = (b.rg - 0.5) * 2.0;
          gl_FragColor = vec4(normalize(vec3(-g.x, -g.y, 1.0)) * 0.5 + 0.5, 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    // Export 1 rich Maple prototype (foliage ~5154 tris + trunk) with ALL 84 maple instance matrices split crimson vs gold!
    // And 1 rich Pine prototype (foliage ~486 tris + trunk) with ALL ~320 iconic valley pine matrices!
    // Thinning maple foliage slightly (every 2nd card if > 3200 tris) keeps crisp lush crowns while saving GPU fillrate!
    function thinQuadMesh(g, stride = 2) {
      const a = geoToArrays(g);
      if (stride <= 1) return a;
      const idx = [];
      // Foliage sprays are quads (2 tris = 6 indices each)
      for (let k = 0; k < a.idx.length; k += 6 * stride) {
        if (k + 5 < a.idx.length) idx.push(a.idx[k], a.idx[k + 1], a.idx[k + 2], a.idx[k + 3], a.idx[k + 4], a.idx[k + 5]);
      }
      return { pos: a.pos, nor: a.nor, uv: a.uv, idx: new Uint32Array(idx) };
    }
    if (mapleMeshes.length > 0) {
      const protoM = mapleMeshes[0];
      const tm = thinQuadMesh(protoM.geometry, 2); // ~2577 lush maple spray tris per tree
      await saveBin('meshes/flora_maple_fol.cmesh', encodeCMesh(tm.pos, tm.nor, tm.uv, tm.idx));
      const crimsonInst = [], goldInst = [];
      let idxM = 0;
      for (const im of mapleMeshes) {
        for (const row of extractInstList(im)) {
          if ((idxM++ % 3) === 0) goldInst.push(row); else crimsonInst.push(row);
        }
      }
      await saveBin('meshes/flora_maple_crimson.cinst', encodeCInst(crimsonInst));
      await saveBin('meshes/flora_maple_gold.cinst', encodeCInst(goldInst));
      // Merge maple trunks into one clean static mesh? No, use prototype trunk + same instances!
      const protoTrunk = mapleTrunks[0];
      const tk = geoToArrays(protoTrunk.geometry);
      await saveBin('meshes/flora_maple_trunk.cmesh', encodeCMesh(tk.pos, tk.nor, tk.uv, tk.idx));
      const allMapleTrunkInst = [];
      for (const im of mapleTrunks) allMapleTrunkInst.push(...extractInstList(im));
      await saveBin('meshes/flora_maple_trunks.cinst', encodeCInst(allMapleTrunkInst));
    }
    if (pineMeshes.length > 0) {
      const protoP = pineMeshes[0];
      const tp = geoToArrays(protoP.geometry); // only 486 tris!
      await saveBin('meshes/flora_pine_fol.cmesh', encodeCMesh(tp.pos, tp.nor, tp.uv, tp.idx));
      const pineInst = [];
      for (const im of pineMeshes) {
        for (const row of extractInstList(im)) {
          // Keep all pines within valley view radius (< 170m from main valley)
          if (Math.hypot(row[0], row[2] + 20) < 175) pineInst.push(row);
        }
      }
      await saveBin('meshes/flora_pine.cinst', encodeCInst(pineInst));
      const protoPT = pineTrunks[0];
      const tpk = geoToArrays(protoPT.geometry);
      await saveBin('meshes/flora_pine_trunk.cmesh', encodeCMesh(tpk.pos, tpk.nor, tpk.uv, tpk.idx));
      const pineTInst = [];
      for (const im of pineTrunks) {
        for (const row of extractInstList(im)) {
          if (Math.hypot(row[0], row[2] + 20) < 175) pineTInst.push(row);
        }
      }
      await saveBin('meshes/flora_pine_trunks.cinst', encodeCInst(pineTInst));
    }

    // =========================================================================
    // PHASE 8: WATER NORMAL, WATERFALL FOAM & VOLUMETRIC FX TEXTURES
    // =========================================================================
    await log('Phase 8: Baking lake water normal, waterfall foam & volumetric FX textures...');
    await renderMatToPng('textures/water_normal.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        float wh(vec2 p){
          float s = 0.0;
          s += sin(p.x * 18.85 + p.y * 6.283 + fbm2(p * 8.0) * 2.5) * 0.35;
          s += sin(p.x * 31.42 - p.y * 25.13 + fbm2(p * 14.0 + 3.7) * 2.0) * 0.22;
          s += fbm2(p * 24.0 + 9.2) * 0.45;
          return s;
        }
        void main() {
          float e = 0.0025;
          float hx = wh(vUv + vec2(e, 0.0)) - wh(vUv - vec2(e, 0.0));
          float hy = wh(vUv + vec2(0.0, e)) - wh(vUv - vec2(0.0, e));
          vec3 n = normalize(vec3(-hx * 1.4, -hy * 1.4, 1.0));
          gl_FragColor = vec4(n * 0.5 + 0.5, 1.0);
        }`,
      depthTest: false, depthWrite: false,
    }), 1024, 1024, true);

    await renderMatToPng('textures/waterfall_foam.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float edge = smoothstep(0.0, 0.14, vUv.x) * smoothstep(1.0, 0.86, vUv.x);
          float st1 = fbm2(vec2(vUv.x * 18.0, vUv.y * 3.5));
          float st2 = fbm2(vec2(vUv.x * 42.0 + 5.1, vUv.y * 7.0));
          float foam = smoothstep(0.24, 0.72, st1 * 0.65 + st2 * 0.35) * edge;
          float topFade = smoothstep(1.0, 0.92, vUv.y);
          float botMist = smoothstep(0.0, 0.25, vUv.y);
          float a = clamp(foam * (0.75 + 0.25 * (1.0 - botMist)) * topFade + (1.0 - botMist) * 0.5 * edge, 0.0, 0.92);
          vec3 c = mix(vec3(0.76, 0.88, 0.92), vec3(1.0, 0.99, 0.98), foam);
          gl_FragColor = vec4(c, a);
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 1024, true);

    // Soft volumetric mist / cloud puff texture
    await renderMatToPng('textures/fx_mist.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          vec2 q = vUv * 2.0 - 1.0; float r = length(q);
          float n = fbm2(vUv * 5.0 + 2.7);
          float a = smoothstep(1.0, 0.18, r + (n - 0.5) * 0.35) * (0.45 + 0.55 * n);
          gl_FragColor = vec4(vec3(0.95, 0.93, 0.96), clamp(a * 0.65, 0.0, 1.0));
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    // Volumetric fire & frost-lightning jet textures (additive!)
    await renderMatToPng('textures/fx_fire.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float n = fbm2(vec2(vUv.x * 7.0, vUv.y * 4.0 + 1.7)) * 0.65 + fbm2(vec2(vUv.x * 16.0, vUv.y * 9.0)) * 0.35;
          float fade = smoothstep(0.0, 0.08, vUv.y) * smoothstep(1.0, 0.22, vUv.y);
          float core = (0.35 + 0.85 * n) * fade;
          vec3 c = mix(vec3(1.0, 0.22, 0.02), vec3(1.0, 0.72, 0.18), smoothstep(0.25, 0.68, core));
          c = mix(c, vec3(1.0, 0.98, 0.88), smoothstep(0.65, 0.95, core));
          gl_FragColor = vec4(c * core, clamp(core, 0.0, 1.0));
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    await renderMatToPng('textures/fx_frost.png', new THREE.ShaderMaterial({
      vertexShader: VS_QUAD,
      fragmentShader: `
        varying vec2 vUv; ${M.GLSL_NOISE}
        void main() {
          float n = fbm2(vec2(vUv.x * 9.0, vUv.y * 5.0 + 4.3));
          float bolt = pow(1.0 - abs(fbm2(vec2(vUv.x * 5.0, vUv.y * 14.0)) * 2.0 - 1.0), 4.0);
          float fade = smoothstep(0.0, 0.08, vUv.y) * smoothstep(1.0, 0.20, vUv.y);
          float core = (0.35 + 0.70 * n + 0.65 * bolt) * fade;
          vec3 c = mix(vec3(0.18, 0.58, 1.0), vec3(0.88, 0.97, 1.0), clamp(core * 0.85 + bolt * 0.5, 0.0, 1.0));
          gl_FragColor = vec4(c * core, clamp(core, 0.0, 1.0));
        }`,
      depthTest: false, depthWrite: false,
    }), 512, 512, true);

    // =========================================================================
    // PHASE 9: 100% BIT-EXACT 90-SECOND STEREO SOUNDTRACK FROM 85_audio.js!
    // =========================================================================
    await log('Phase 9: Synthesizing 100% original 90s stereo erhu/taiko/dragon soundtrack...');
    if (M.Score && M.synth) {
      const p = M.Score.params();
      const [bufL, bufR] = M.synth(p);
      const numSamples = bufL.length;
      const sr = p.SR || 44100;
      const wavBuf = new ArrayBuffer(44 + numSamples * 4);
      const dv = new DataView(wavBuf);
      const ws = (off, s) => { for (let i = 0; i < s.length; i++) dv.setUint8(off + i, s.charCodeAt(i)); };
      ws(0, 'RIFF'); dv.setUint32(4, 36 + numSamples * 4, true); ws(8, 'WAVE');
      ws(12, 'fmt '); dv.setUint32(16, 16, true); dv.setUint16(20, 1, true); dv.setUint16(22, 2, true);
      dv.setUint32(24, sr, true); dv.setUint32(28, sr * 4, true); dv.setUint16(32, 4, true); dv.setUint16(34, 16, true);
      ws(36, 'data'); dv.setUint32(40, numSamples * 4, true);
      let o = 44;
      for (let i = 0; i < numSamples; i++) {
        const l = Math.max(-1, Math.min(1, bufL[i]));
        const r = Math.max(-1, Math.min(1, bufR[i]));
        dv.setInt16(o, (l * 32767) | 0, true);
        dv.setInt16(o + 2, (r * 32767) | 0, true);
        o += 4;
      }
      await saveBin('_raw/crimson_score.wav', wavBuf);
    }

    await log('ALL 9 PHASES COMPLETE!');
    window.__BAKE_DONE = true;
    await post('/done', 'OK', 'text/plain');
  } catch (e) {
    console.error(e);
    window.__BAKE_DONE = true;
    await post('/done', 'ERR: ' + (e && e.stack || e), 'text/plain');
  }
})();
