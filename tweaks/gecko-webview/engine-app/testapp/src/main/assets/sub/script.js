window.fromScript = 42;
try { window.sum = App.add(2, 3); window.text = App.hello("ą\"x"); } catch (e) { window.sum = String(e); }
