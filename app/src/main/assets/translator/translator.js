"use strict";
// Translates sentences with the engine of Firefox. The app calls `translate` and hears the answer through `Tomesmith`.

// As Firefox has it, for models with "alphas" in their name.
const CONFIG = `beam-size: 1
normalize: 1.0
word-penalty: 0
max-length-break: 128
mini-batch-words: 1024
workspace: 128
max-length-factor: 2.0
skip-cost: true
cpu-threads: 0
quiet: true
quiet-translation: true
gemm-precision: int8shiftAlphaAll
alignment: soft
`;

let engine = null;
let service = null;
// One model at a time, because each of them takes a lot of memory.
let loaded = { pair: null, model: null };
// One translation after the other: the app waits for each of them anyway.
let queue = Promise.resolve();

async function bytes(name) {
  const answer = await fetch(name);
  if (!answer.ok) throw new Error(`${name}: ${answer.status}`);
  return new Uint8Array(await answer.arrayBuffer());
}

async function start() {
  const wasm = await bytes("engine.wasm");
  return new Promise((resolve, reject) => {
    const module = loadBergamot({
      // The script of Firefox compiles at once, which older engines (Android 13) allow only in a worker for anything
      // larger than 4 KB. Compiled here without waiting, it works everywhere.
      instantiateWasm(imports, receive) {
        WebAssembly.instantiate(wasm, imports).then((result) => receive(result.instance, result.module), reject);
        return {};
      },
      print() {},
      printErr() {},
      onAbort(why) { reject(new Error(`The engine stopped: ${why}`)); },
      // The module is returned only after this script has gone on.
      onRuntimeInitialized() { Promise.resolve().then(() => resolve(module)); },
    });
  });
}

function aligned(data, alignment) {
  const memory = new engine.AlignedMemory(data.length, alignment);
  memory.getByteArrayView().set(data);
  return memory;
}

async function modelOf(pair, vocabularies) {
  if (loaded.pair === pair) return loaded.model;
  if (loaded.model) loaded.model.delete();
  loaded = { pair: null, model: null };
  const [from, to] = pair.split("_");
  const vocabs = new engine.AlignedMemoryList();
  for (const name of vocabularies) vocabs.push_back(aligned(await bytes(`pair/${pair}/${name}`), 64));
  const model = new engine.TranslationModel(from, to, CONFIG, aligned(await bytes(`pair/${pair}/model`), 256), null, vocabs, null);
  loaded = { pair, model };
  return model;
}

async function translateNow(pair, vocabularies, html) {
  if (!engine) {
    engine = await start();
    service = new engine.BlockingService({ cacheSize: 0 });
  }
  const model = await modelOf(pair, vocabularies);
  const input = new engine.VectorString();
  const options = new engine.VectorResponseOptions();
  try {
    input.push_back(html);
    options.push_back({ qualityScores: false, alignment: true, html: true });
    const responses = service.translate(model, input, options);
    try {
      return responses.get(0).getTranslatedText();
    } finally {
      responses.delete();
    }
  } finally {
    input.delete();
    options.delete();
  }
}

// Called by the app. [pair] is a folder such as "en_ru", [vocabularies] the names of its vocabulary files.
function translate(id, pair, vocabularies, html) {
  queue = queue.then(() => translateNow(pair, vocabularies, html)).then(
    (text) => Tomesmith.answer(id, text),
    (error) => Tomesmith.fail(id, String(error && error.message || error)),
  );
}
