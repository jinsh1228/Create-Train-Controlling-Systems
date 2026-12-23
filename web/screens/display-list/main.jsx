import { mount, useFacility } from '@trainlcd/sdk';
import './style.css';

// A board painted in Java, such as those of line operation: the mod lays the screen out (the same geometry it
// hit-tests clicks against) and sends the painting as a list in CSS pixels: rectangles, outlines, circles, arrows, strokes and fitted text.
const justify = { left: 'flex-start', center: 'center', right: 'flex-end' };

function arrow(direction, color) {
  const path = direction > 0 ? 'M2 1L9 5L2 9Z' : 'M8 1L1 5L8 9Z';
  return 'data:image/svg+xml;utf8,' + encodeURIComponent(
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 10 10"><path d="${path}" fill="${color}"/></svg>`);
}

function Item({ item }) {
  const [kind, left, top, width, height] = item;
  const box = { left, top, width, height };
  switch (kind) {
    case 'r': return <div class="shape" style={{ ...box, background: item[5] }} />;
    case 'o': return <div class="shape" style={{ ...box, border: `${item[6]}px solid ${item[5]}` }} />;
    case 'c': return <div class="shape round" style={{ ...box, background: item[5] }} />;
    case 'a': {
      const size = Math.min(width, height) * .62;
      return <img class="shape" src={arrow(item[5], item[6])}
        style={{ left: left + (width - size) / 2, top: top + (height - size) / 2, width: size, height: size }} />;
    }
    case 'l': {
      // A stroke between two points: a thin box turned about its centre.
      const [, x0, y0, x1, y1, thickness, color] = item;
      const length = Math.hypot(x1 - x0, y1 - y0);
      const angle = Math.atan2(y1 - y0, x1 - x0);
      return <div class="shape" style={{ left: (x0 + x1) / 2 - length / 2, top: (y0 + y1) / 2 - thickness / 2, width: length, height: thickness,
        background: color, transform: `rotate(${angle}rad)` }} />;
    }
    case 't': return <div class="text" style={{ ...box, color: item[6], justifyContent: justify[item[7]], fontSize: item[8] }}>{item[5]}</div>;
    default: return null;
  }
}

function Display() {
  const screen = useFacility();
  if (!screen?.items) return <div class="screen" />;
  return <div class="screen">{screen.items.map((item, index) => <Item key={index} item={item} />)}</div>;
}

mount(Display);
