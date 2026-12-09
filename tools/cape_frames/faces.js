// Escribe las caras de una capa de capes.js (todos sus fotogramas, W × H en RGBA, uno detrás de otro) en un archivo.
// Uso: node tools/cape_frames/faces.js <capa> <archivo>   (lo usa build.py)
const fs = require('fs');
const path = require('path');
const { CAPES, Face, W, H } = require(path.join(__dirname, 'capes.js'));
const [name, out] = process.argv.slice(2);
const cape = CAPES[name];
if (!cape) throw new Error('no such cape: ' + name);
const data = cape.prep();
const buffer = Buffer.alloc(W * H * 4 * cape.frames);
for (let k = 0; k < cape.frames; k++) {
	const face = new Face();
	cape.draw(face, k, cape.frames, data);
	Buffer.from(face.d.buffer).copy(buffer, k * W * H * 4);
}
fs.writeFileSync(out, buffer);
console.log(`${name}: ${cape.frames} frames`);
