// Minimal BLAKE3 implementation for Cloudflare Pages asset hashes.
// Pages hash = first 32 hex chars of BLAKE3(base64(fileContents) + extensionWithoutDot).
const IV = [0x6a09e667,0xbb67ae85,0x3c6ef372,0xa54ff53a,0x510e527f,0x9b05688c,0x1f83d9ab,0x5be0cd19];
const MSG_PERMUTATION = [2,6,3,10,7,0,4,13,1,11,12,5,9,14,15,8];
const CHUNK_START = 1, CHUNK_END = 2, PARENT = 4, ROOT = 8;
const rotr = (x,n) => ((x >>> n) | (x << (32-n))) >>> 0;
function g(state,a,b,c,d,mx,my){
  state[a] = (state[a] + state[b] + mx) >>> 0;
  state[d] = rotr(state[d] ^ state[a], 16);
  state[c] = (state[c] + state[d]) >>> 0;
  state[b] = rotr(state[b] ^ state[c], 12);
  state[a] = (state[a] + state[b] + my) >>> 0;
  state[d] = rotr(state[d] ^ state[a], 8);
  state[c] = (state[c] + state[d]) >>> 0;
  state[b] = rotr(state[b] ^ state[c], 7);
}
function roundFn(state,m){
  g(state,0,4,8,12,m[0],m[1]); g(state,1,5,9,13,m[2],m[3]);
  g(state,2,6,10,14,m[4],m[5]); g(state,3,7,11,15,m[6],m[7]);
  g(state,0,5,10,15,m[8],m[9]); g(state,1,6,11,12,m[10],m[11]);
  g(state,2,7,8,13,m[12],m[13]); g(state,3,4,9,14,m[14],m[15]);
}
function permute(m){ return MSG_PERMUTATION.map(i => m[i]); }
function compress(cv, blockWords, counter, blockLen, flags){
  const state = [...cv, IV[0],IV[1],IV[2],IV[3], counter >>> 0, Math.floor(counter / 4294967296) >>> 0, blockLen, flags];
  let m = [...blockWords];
  for(let round=0; round<7; round++){
    roundFn(state,m);
    if(round < 6) m = permute(m);
  }
  const out = new Array(16);
  for(let i=0;i<8;i++) out[i] = (state[i] ^ state[i+8]) >>> 0;
  for(let i=0;i<8;i++) out[i+8] = (state[i+8] ^ cv[i]) >>> 0;
  return out;
}
function wordsFromBlock(block){
  const words = new Array(16).fill(0);
  for(let i=0;i<block.length;i++) words[Math.floor(i/4)] |= block[i] << ((i%4)*8);
  return words.map(x => x >>> 0);
}
function outputChainingValue(output){
  return compress(output.cv, output.blockWords, output.counter, output.blockLen, output.flags).slice(0,8);
}
function chunkOutput(chunk, chunkCounter, isRoot){
  let cv = [...IV];
  const blockCount = Math.max(1, Math.ceil(chunk.length / 64));
  for(let i=0;i<blockCount;i++){
    const block = chunk.subarray(i*64, Math.min((i+1)*64, chunk.length));
    const isLast = i === blockCount - 1;
    let flags = 0;
    if(i === 0) flags |= CHUNK_START;
    if(isLast){
      flags |= CHUNK_END;
      if(isRoot) flags |= ROOT;
      return { cv, blockWords: wordsFromBlock(block), counter: chunkCounter, blockLen: block.length, flags };
    }
    cv = compress(cv, wordsFromBlock(block), chunkCounter, block.length, flags).slice(0,8);
  }
}
function parentOutput(left, right, isRoot){
  const blockWords = [...outputChainingValue(left), ...outputChainingValue(right)];
  return { cv:[...IV], blockWords, counter:0, blockLen:64, flags:PARENT | (isRoot ? ROOT : 0) };
}
function treeOutput(chunks, start, end, isRoot){
  const count = end - start;
  if(count === 1) return chunkOutput(chunks[start], start, isRoot);
  let leftCount = 1;
  while(leftCount * 2 < count) leftCount *= 2;
  const left = treeOutput(chunks, start, start + leftCount, false);
  const right = treeOutput(chunks, start + leftCount, end, false);
  return parentOutput(left, right, isRoot);
}
export function blake3Hex(input){
  const bytes = Buffer.isBuffer(input) ? input : Buffer.from(input);
  const chunks = [];
  if(bytes.length === 0) chunks.push(Buffer.alloc(0));
  for(let i=0;i<bytes.length;i+=1024) chunks.push(bytes.subarray(i, Math.min(i+1024, bytes.length)));
  const output = treeOutput(chunks, 0, chunks.length, true);
  const words = compress(output.cv, output.blockWords, output.counter, output.blockLen, output.flags);
  const out = Buffer.alloc(32);
  for(let i=0;i<8;i++) out.writeUInt32LE(words[i] >>> 0, i*4);
  return out.toString('hex');
}
if(blake3Hex('') !== 'af1349b9f5f9a1a6a0404dea36dcc9499bcb25c9adc112b7cc9a93cae41f3262') throw new Error('BLAKE3 empty vector failed');
if(blake3Hex('abc') !== '6437b3ac38465133ffb63b75273a8db548c558465d79db03fd359c6cd5bd9d85') throw new Error('BLAKE3 abc vector failed');

