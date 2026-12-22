/**
 * Real-time WebGL 20-LUT color grading renderer for HTMLVideoElement.
 * Mirrors the exact color grading math in backend/app/services/lut_generator.py
 * plus FFmpeg cover-crop, gentle Ken Burns glide, subtle vignette, and Before/After split compare.
 */

export const LUT_INDEX_MAP: Record<string, number> = {
  natural_true_color: 0,
  japanese_airy: 1,
  kyoto_cyan_film: 2,
  hokkaido_snow: 3,
  tokyo_street: 4,
  island_aqua: 5,
  kodak_portra_gold: 6,
  fuji_classic_chrome: 7,
  retro_90s_brown: 8,
  old_town_amber: 9,
  bw_documentary: 10,
  cinematic_teal_orange: 11,
  nordic_wilderness: 12,
  morocco_warm_sand: 13,
  cyber_neon_night: 14,
  epic_moody_dark: 15,
  cafe_warm_roast: 16,
  dessert_cream_soft: 17,
  night_market_vivid: 18,
  clean_bright_white: 19,
};

/** Fallback CSS filter approximations when WebGL is unavailable */
export const LUT_CSS_FALLBACK: Record<string, string> = {
  japanese_airy: 'brightness(1.06) contrast(0.95) saturate(0.9) hue-rotate(-4deg)',
  kyoto_cyan_film: 'contrast(1.04) saturate(0.82) hue-rotate(-8deg)',
  hokkaido_snow: 'brightness(1.05) saturate(0.88) hue-rotate(-10deg)',
  tokyo_street: 'contrast(1.22) saturate(0.92)',
  island_aqua: 'contrast(1.08) saturate(1.18) hue-rotate(-6deg)',
  kodak_portra_gold: 'contrast(1.06) saturate(1.05) sepia(0.14)',
  fuji_classic_chrome: 'contrast(1.14) saturate(0.78)',
  retro_90s_brown: 'brightness(1.03) contrast(0.96) saturate(0.84) sepia(0.22)',
  old_town_amber: 'contrast(1.1) saturate(1.08) sepia(0.24)',
  bw_documentary: 'grayscale(1) contrast(1.25)',
  cinematic_teal_orange: 'contrast(1.16) saturate(1.08)',
  nordic_wilderness: 'contrast(1.14) saturate(0.72) hue-rotate(-12deg)',
  morocco_warm_sand: 'contrast(1.09) saturate(0.95) sepia(0.2)',
  cyber_neon_night: 'contrast(1.2) saturate(1.24) hue-rotate(8deg)',
  epic_moody_dark: 'brightness(0.9) contrast(1.18) saturate(0.7)',
  cafe_warm_roast: 'contrast(1.08) saturate(1.05) sepia(0.16)',
  dessert_cream_soft: 'brightness(1.06) contrast(0.96) saturate(0.94)',
  night_market_vivid: 'contrast(1.12) saturate(1.22)',
  natural_true_color: 'contrast(1.04) saturate(1.03)',
  clean_bright_white: 'brightness(1.05) saturate(1.02)',
};

const VERTEX_SHADER_SRC = `
attribute vec2 a_pos;
attribute vec2 a_uv;
varying vec2 v_uv;
void main() {
  gl_Position = vec4(a_pos, 0.0, 1.0);
  v_uv = a_uv;
}
`;

const FRAGMENT_SHADER_SRC = `
precision mediump float;
varying vec2 v_uv;

uniform sampler2D u_tex;
uniform int u_lutId;
uniform float u_intensity;
uniform float u_srcAspect;
uniform float u_dstAspect;
uniform float u_kenBurnsT;
uniform int u_kenBurnsOn;
uniform float u_splitX; // 0.0 = full graded, 1.0 = full original, 0.5 = split compare

float s_curve(float x, float strength) {
  return clamp(x + strength * (x - 0.5) * x * (1.0 - x) * 4.0, 0.0, 1.0);
}

vec3 s_curve3(vec3 c, float strength) {
  return vec3(
    s_curve(c.r, strength),
    s_curve(c.g, strength),
    s_curve(c.b, strength)
  );
}

vec3 apply_sat(vec3 c, float factor) {
  float lum = dot(c, vec3(0.2126, 0.7152, 0.0722));
  return clamp(vec3(lum) + (c - vec3(lum)) * factor, 0.0, 1.0);
}

vec3 apply_lut(vec3 rgb, int id) {
  float r = rgb.r;
  float g = rgb.g;
  float b = rgb.b;
  float luma = dot(rgb, vec3(0.2126, 0.7152, 0.0722));
  vec3 outC = rgb;

  if (id == 1) { // japanese_airy
    outC = vec3(clamp(r * 0.96 + 0.04, 0.0, 1.0), clamp(g * 0.98 + 0.045, 0.0, 1.0), clamp(b * 1.02 + 0.055, 0.0, 1.0));
    outC = apply_sat(outC, 0.90);
  } else if (id == 2) { // kyoto_cyan_film
    outC = vec3(s_curve(r * 0.94 + 0.02, 0.15), s_curve(g * 1.01 + 0.02, 0.15), s_curve(b * 1.04 + 0.03, 0.12));
    outC = apply_sat(outC, 0.82);
  } else if (id == 3) { // hokkaido_snow
    outC = vec3(clamp(r * 0.95 + 0.03, 0.0, 1.0), clamp(g * 0.99 + 0.035, 0.0, 1.0), clamp(b * 1.06 + 0.04, 0.0, 1.0));
    outC = apply_sat(outC, 0.88);
  } else if (id == 4) { // tokyo_street
    outC = vec3(s_curve(r, 0.42), s_curve(g, 0.42), s_curve(b * 1.05, 0.38));
    outC = apply_sat(outC, 0.92);
  } else if (id == 5) { // island_aqua
    outC = vec3(s_curve(r * 1.02, 0.18), s_curve(g * 1.05, 0.18), s_curve(b * 1.08, 0.15));
    outC = apply_sat(outC, 1.18);
  } else if (id == 6) { // kodak_portra_gold
    outC = vec3(s_curve(r * 1.05 + 0.02, 0.16), s_curve(g * 1.01 + 0.015, 0.16), s_curve(b * 0.92 + 0.02, 0.14));
    outC = apply_sat(outC, 1.04);
  } else if (id == 7) { // fuji_classic_chrome
    outC = vec3(s_curve(r * 0.98 + 0.01, 0.28), s_curve(g * 0.99 + 0.015, 0.28), s_curve(b * 0.96 + 0.02, 0.25));
    outC = apply_sat(outC, 0.78);
  } else if (id == 8) { // retro_90s_brown
    outC = vec3(clamp(r * 1.04 + 0.045, 0.0, 1.0), clamp(g * 0.97 + 0.035, 0.0, 1.0), clamp(b * 0.85 + 0.04, 0.0, 1.0));
    outC = apply_sat(outC, 0.84);
  } else if (id == 9) { // old_town_amber
    outC = vec3(s_curve(r * 1.08 + 0.02, 0.22), s_curve(g * 0.99 + 0.01, 0.22), s_curve(b * 0.84 + 0.01, 0.20));
    outC = apply_sat(outC, 1.08);
  } else if (id == 10) { // bw_documentary
    float bw = s_curve(luma, 0.45);
    outC = vec3(bw, bw, bw);
  } else if (id == 11) { // cinematic_teal_orange
    float shadow = clamp(1.0 - luma * 1.6, 0.0, 1.0);
    float high = clamp((luma - 0.35) * 1.5, 0.0, 1.0);
    outC = vec3(
      s_curve(clamp(r - 0.06 * shadow + 0.08 * high, 0.0, 1.0), 0.30),
      s_curve(clamp(g + 0.02 * shadow + 0.02 * high, 0.0, 1.0), 0.28),
      s_curve(clamp(b + 0.09 * shadow - 0.07 * high, 0.0, 1.0), 0.30)
    );
    outC = apply_sat(outC, 1.06);
  } else if (id == 12) { // nordic_wilderness
    outC = vec3(s_curve(r * 0.90 + 0.01, 0.30), s_curve(g * 0.98 + 0.015, 0.28), s_curve(b * 1.07 + 0.025, 0.28));
    outC = apply_sat(outC, 0.72);
  } else if (id == 13) { // morocco_warm_sand
    outC = vec3(s_curve(r * 1.07 + 0.02, 0.22), s_curve(g * 1.00 + 0.01, 0.20), s_curve(b * 0.86 + 0.01, 0.20));
    outC = apply_sat(outC, 0.95);
  } else if (id == 14) { // cyber_neon_night
    float shadow = clamp(1.0 - luma * 1.5, 0.0, 1.0);
    outC = vec3(
      s_curve(clamp(r + 0.06 * luma, 0.0, 1.0), 0.38),
      s_curve(clamp(g * 0.93 + 0.03 * shadow, 0.0, 1.0), 0.36),
      s_curve(clamp(b + 0.10 * shadow + 0.05 * luma, 0.0, 1.0), 0.38)
    );
    outC = apply_sat(outC, 1.24);
  } else if (id == 15) { // epic_moody_dark
    outC = vec3(s_curve(clamp(r * 0.88, 0.0, 1.0), 0.35), s_curve(clamp(g * 0.90, 0.0, 1.0), 0.35), s_curve(clamp(b * 0.94 + 0.01, 0.0, 1.0), 0.35));
    outC = apply_sat(outC, 0.70);
  } else if (id == 16) { // cafe_warm_roast
    outC = vec3(s_curve(r * 1.06 + 0.025, 0.18), s_curve(g * 1.00 + 0.015, 0.18), s_curve(b * 0.88 + 0.015, 0.16));
    outC = apply_sat(outC, 1.05);
  } else if (id == 17) { // dessert_cream_soft
    outC = vec3(clamp(r * 1.03 + 0.045, 0.0, 1.0), clamp(g * 1.01 + 0.04, 0.0, 1.0), clamp(b * 0.98 + 0.045, 0.0, 1.0));
    outC = apply_sat(outC, 0.94);
  } else if (id == 18) { // night_market_vivid
    outC = vec3(s_curve(r * 1.07 + 0.015, 0.25), s_curve(g * 1.02 + 0.01, 0.25), s_curve(b * 0.98 + 0.01, 0.25));
    outC = apply_sat(outC, 1.22);
  } else if (id == 19) { // clean_bright_white
    outC = vec3(clamp(r * 1.03 + 0.025, 0.0, 1.0), clamp(g * 1.03 + 0.025, 0.0, 1.0), clamp(b * 1.03 + 0.025, 0.0, 1.0));
    outC = apply_sat(outC, 1.02);
  } else { // 0: natural_true_color
    outC = s_curve3(rgb, 0.10);
    outC = apply_sat(outC, 1.03);
  }
  return clamp(outC, 0.0, 1.0);
}

void main() {
  // Center-fill cover crop matching FFmpeg force_original_aspect_ratio=increase,crop
  vec2 uv = v_uv;
  if (u_srcAspect > u_dstAspect) {
    float scaleX = u_dstAspect / u_srcAspect;
    uv.x = (uv.x - 0.5) * scaleX + 0.5;
  } else {
    float scaleY = u_srcAspect / u_dstAspect;
    uv.y = (uv.y - 0.5) * scaleY + 0.5;
  }

  // Gentle Cinema Slider glide matching renderer.py ken_burns (1.06x crop pan)
  if (u_kenBurnsOn == 1) {
    float zoom = 1.0 / 1.06;
    float panOffset = (1.0 - zoom) * clamp(u_kenBurnsT, 0.0, 1.0);
    uv.x = uv.x * zoom + panOffset;
    uv.y = (uv.y - 0.5) * zoom + 0.5;
  }

  vec3 orig = texture2D(u_tex, clamp(uv, 0.0, 1.0)).rgb;

  // Before/After split compare
  if (v_uv.x < u_splitX) {
    gl_FragColor = vec4(orig, 1.0);
    return;
  }

  vec3 graded = orig;
  if (u_intensity > 0.02) {
    vec3 lutColor = apply_lut(orig, u_lutId);
    graded = mix(orig, lutColor, clamp(u_intensity, 0.0, 1.0));
  }

  // Subtle vignette matching FFmpeg vignette=PI/6
  vec2 centered = (v_uv - 0.5) * 2.0;
  float dist = length(centered);
  float vig = clamp(1.0 - dist * dist * 0.14, 0.78, 1.0);
  graded *= vig;

  gl_FragColor = vec4(graded, 1.0);
}
`;

export interface WebGLLutParams {
  lutId: string;
  intensity: number;
  srcAspect: number;
  dstAspect: number;
  kenBurnsOn: boolean;
  kenBurnsT: number;
  splitX: number; // 0 = full graded, 1 = full original, 0.5 = 50/50 split
}

export class WebGLLutRenderer {
  private gl: WebGLRenderingContext;
  private program: WebGLProgram;
  private texture: WebGLTexture;
  private uniforms: {
    lutId: WebGLUniformLocation | null;
    intensity: WebGLUniformLocation | null;
    srcAspect: WebGLUniformLocation | null;
    dstAspect: WebGLUniformLocation | null;
    kenBurnsT: WebGLUniformLocation | null;
    kenBurnsOn: WebGLUniformLocation | null;
    splitX: WebGLUniformLocation | null;
  };

  private constructor(gl: WebGLRenderingContext, program: WebGLProgram, texture: WebGLTexture) {
    this.gl = gl;
    this.program = program;
    this.texture = texture;
    this.uniforms = {
      lutId: gl.getUniformLocation(program, 'u_lutId'),
      intensity: gl.getUniformLocation(program, 'u_intensity'),
      srcAspect: gl.getUniformLocation(program, 'u_srcAspect'),
      dstAspect: gl.getUniformLocation(program, 'u_dstAspect'),
      kenBurnsT: gl.getUniformLocation(program, 'u_kenBurnsT'),
      kenBurnsOn: gl.getUniformLocation(program, 'u_kenBurnsOn'),
      splitX: gl.getUniformLocation(program, 'u_splitX'),
    };
  }

  static create(canvas: HTMLCanvasElement): WebGLLutRenderer | null {
    const gl = canvas.getContext('webgl', {
      alpha: false,
      antialias: false,
      preserveDrawingBuffer: false,
      powerPreference: 'high-performance',
    });
    if (!gl) return null;

    const compile = (type: number, src: string): WebGLShader | null => {
      const sh = gl.createShader(type);
      if (!sh) return null;
      gl.shaderSource(sh, src);
      gl.compileShader(sh);
      if (!gl.getShaderParameter(sh, gl.COMPILE_STATUS)) {
        gl.deleteShader(sh);
        return null;
      }
      return sh;
    };

    const vs = compile(gl.VERTEX_SHADER, VERTEX_SHADER_SRC);
    const fs = compile(gl.FRAGMENT_SHADER, FRAGMENT_SHADER_SRC);
    if (!vs || !fs) return null;

    const prog = gl.createProgram();
    if (!prog) return null;
    gl.attachShader(prog, vs);
    gl.attachShader(prog, fs);
    gl.linkProgram(prog);
    if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) {
      gl.deleteProgram(prog);
      return null;
    }

    gl.useProgram(prog);

    // Fullscreen quad: pos (x,y) + uv (u,v) with V flipped for HTMLVideoElement
    const vertices = new Float32Array([
      -1, -1, 0, 1,
       1, -1, 1, 1,
      -1,  1, 0, 0,
       1,  1, 1, 0,
    ]);
    const buf = gl.createBuffer();
    gl.bindBuffer(gl.ARRAY_BUFFER, buf);
    gl.bufferData(gl.ARRAY_BUFFER, vertices, gl.STATIC_DRAW);

    const aPos = gl.getAttribLocation(prog, 'a_pos');
    const aUv = gl.getAttribLocation(prog, 'a_uv');
    gl.enableVertexAttribArray(aPos);
    gl.vertexAttribPointer(aPos, 2, gl.FLOAT, false, 16, 0);
    gl.enableVertexAttribArray(aUv);
    gl.vertexAttribPointer(aUv, 2, gl.FLOAT, false, 16, 8);

    const tex = gl.createTexture();
    if (!tex) return null;
    gl.bindTexture(gl.TEXTURE_2D, tex);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_S, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_WRAP_T, gl.CLAMP_TO_EDGE);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MIN_FILTER, gl.LINEAR);
    gl.texParameteri(gl.TEXTURE_2D, gl.TEXTURE_MAG_FILTER, gl.LINEAR);

    return new WebGLLutRenderer(gl, prog, tex);
  }

  renderFrame(source: HTMLVideoElement | HTMLImageElement, params: WebGLLutParams): boolean {
    const gl = this.gl;
    if (gl.isContextLost()) return false;
    if (source instanceof HTMLVideoElement && source.readyState < 2) return false;

    gl.viewport(0, 0, gl.canvas.width, gl.canvas.height);
    gl.useProgram(this.program);
    gl.bindTexture(gl.TEXTURE_2D, this.texture);
    try {
      gl.texImage2D(gl.TEXTURE_2D, 0, gl.RGBA, gl.RGBA, gl.UNSIGNED_BYTE, source);
    } catch {
      return false;
    }

    const lutNum = LUT_INDEX_MAP[params.lutId] ?? 0;
    gl.uniform1i(this.uniforms.lutId, lutNum);
    gl.uniform1f(this.uniforms.intensity, params.intensity);
    gl.uniform1f(this.uniforms.srcAspect, Math.max(0.2, params.srcAspect));
    gl.uniform1f(this.uniforms.dstAspect, Math.max(0.2, params.dstAspect));
    gl.uniform1i(this.uniforms.kenBurnsOn, params.kenBurnsOn ? 1 : 0);
    gl.uniform1f(this.uniforms.kenBurnsT, params.kenBurnsT);
    gl.uniform1f(this.uniforms.splitX, params.splitX);

    gl.drawArrays(gl.TRIANGLE_STRIP, 0, 4);
    return true;
  }

  destroy(): void {
    try {
      this.gl.deleteTexture(this.texture);
      this.gl.deleteProgram(this.program);
    } catch {
      // ignore
    }
  }
}
