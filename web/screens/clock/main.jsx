import { mount, useClock } from '@trainlcd/sdk';
import './style.css';

function Clock() {
  return <><h1>{useClock().text}</h1><p>CREATE RAILWAY</p></>;
}

mount(Clock);
