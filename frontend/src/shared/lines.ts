/** In Warsaw tram lines are the numbers below 100 (as Lines.java in the backend). */
export const isTram = (line: string) => /^[1-9]\d?$/.test(line);
