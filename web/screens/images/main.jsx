import { mount, useLcd } from '@trainlcd/sdk';
import png from './assets/route.png';
import webp from './assets/route.webp';
import jpeg from './assets/route.jpg';
import svg from './assets/route.svg';
import gif from './assets/motion.gif';
import animatedWebp from './assets/motion.webp';
import apng from './assets/motion.apng';
import './style.css';

function Images() {
  const { width, height } = useLcd();
  return <main>
    <header><b>TrainLCD / Images</b><span>{`${width} × ${height}`}</span></header>
    <section>
      {[['PNG', png], ['WebP', webp], ['JPEG', jpeg], ['SVG', svg],
        ['GIF', gif], ['Animated WebP', animatedWebp], ['APNG', apng]].map(([label, src]) =>
        <article key={label}><small>{label}</small><img src={src} width="96" height="32" alt={label} /></article>)}
      <article class="background"><small>CSS background</small></article>
    </section>
    <footer><img class="moving" src={svg} alt="Moving route" />
      <span>CSS transform + opacity / transparent images</span></footer>
  </main>;
}

mount(Images);
