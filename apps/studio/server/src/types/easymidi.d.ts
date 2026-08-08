declare module "easymidi" {
  export type MidiMessage = {
    channel?: number;
    note?: number;
    velocity?: number;
    controller?: number;
    value?: number;
    number?: number;
    bytes?: number[];
  };

  export function getInputs(): string[];
  export function getOutputs(): string[];

  export class Input {
    constructor(name: string);
    on(event: "noteon" | "noteoff" | "cc" | "program" | "sysex", callback: (message: MidiMessage) => void): void;
    close(): void;
  }
}
