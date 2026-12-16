package android.util;

import java.util.TreeMap;

/** Desktop stand-in for android.util.SparseArray. */
public class SparseArray<E> {
    private final TreeMap<Integer, E> map = new TreeMap<>();

    public SparseArray() {
    }

    public SparseArray(int initialCapacity) {
    }

    public synchronized E get(int key) {
        return map.get(key);
    }

    public synchronized E get(int key, E valueIfKeyNotFound) {
        E v = map.get(key);
        return v == null ? valueIfKeyNotFound : v;
    }

    public synchronized void put(int key, E value) {
        map.put(key, value);
    }

    public synchronized void append(int key, E value) {
        map.put(key, value);
    }

    public synchronized void remove(int key) {
        map.remove(key);
    }

    public synchronized void delete(int key) {
        map.remove(key);
    }

    public synchronized int size() {
        return map.size();
    }

    public synchronized void clear() {
        map.clear();
    }
}
