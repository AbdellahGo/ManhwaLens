// Local Tesseract.js 5 LSTM benchmark. Arguments: npm module, traineddata directory, images, output.
const fs = require("node:fs");
const path = require("node:path");
const { performance } = require("node:perf_hooks");

const [moduleDirectory, langPath, inputs, output] = process.argv.slice(2).map(p => path.resolve(p));
const { createWorker, OEM, PSM } = require(moduleDirectory);

function listImages(directory) {
    return fs.readdirSync(directory, { withFileTypes: true })
        .flatMap(entry => {
            const file = path.join(directory, entry.name);
            return entry.isDirectory() ? listImages(file) : file.endsWith(".png") ? [file] : [];
        }).sort();
}

async function main() {
    const worker = await createWorker("fra", OEM.LSTM_ONLY, { langPath, gzip: false, cacheMethod: "none" });
    const stream = fs.openSync(output, "w");
    try {
        for (const file of listImages(inputs)) {
            const name = path.relative(inputs, file).split(path.sep).join("/");
            const psm = name.startsWith("crop") ? PSM.SINGLE_BLOCK : PSM.SPARSE_TEXT;
            await worker.setParameters({ tessedit_pageseg_mode: psm });
            const started = performance.now();
            const { data } = await worker.recognize(file);
            const ms = performance.now() - started;
            const lines = data.lines.map(line => {
                const { x0, y0, x1, y1 } = line.bbox;
                return { text: line.text.trim(), box: [x0, y0, x1, y1] };
            });
            fs.writeSync(stream, JSON.stringify({ file: name, text: data.text, lines, ms }) + "\n");
        }
    } finally {
        fs.closeSync(stream);
        await worker.terminate();
    }
}

main().catch(error => {
    console.error(error);
    process.exitCode = 1;
});
