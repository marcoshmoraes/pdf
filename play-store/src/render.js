const { chromium } = require('playwright');
const path = require('path');
(async () => {
  const [,, html, out] = process.argv; require('fs').mkdirSync(path.join(out,'dev'),{recursive:true}); require('fs').mkdirSync(path.join(out,'loja'),{recursive:true});
  const jobs = [
    ['devlogo','dev/marcos-moraes-logo-512.png',1],
    ['devlogo','dev/marcos-moraes-logo-1024.png',2],
    ['devheader','dev/marcos-moraes-capa-4096x2304.png',4],
    ['devwordmark','dev/marcos-moraes-logo-horizontal.png',2],
    ['appicon','loja/icone-512.png',1],
    ['feature','loja/imagem-destaque-1024x500.png',1],
    ...[1,2,3,4,5,6,7].map(i=>[`ss${i}`,`loja/tela-${i}.png`,2]),
  ];
  const b = await chromium.launch();
  for (const scale of [1,2,4]) {
    const p = await b.newPage({ viewport:{width:4200,height:2400}, deviceScaleFactor:scale });
    await p.goto('file://'+path.resolve(html)); await p.evaluate(()=>document.fonts.ready);
    for (const [id,file,s] of jobs) if (s===scale) await p.locator('#'+id).screenshot({ path: path.join(out,file) });
    await p.close();
  }
  await b.close();
})();
