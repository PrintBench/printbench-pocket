require "chunky_png"
require "fileutils"
require "json"

module Screens
  module_function

  NAMES = %w[models model-details queue filaments prints printers welcome].freeze

  def targets(options)
    value = options[:target].to_s
    return %w[android ios] if value.empty?
    raise "Use target:ios or target:android" unless %w[ios android].include?(value)
    [value]
  end

  def capture(options)
    targets(options).each do |target|
      dir = "output/#{target}"
      FileUtils.rm_rf(dir)
      FileUtils.mkdir_p(dir)
      if target == "android"
        source = "../android/app/build/screenshots"
        NAMES.each { |name| FileUtils.rm_f("#{source}/#{name}.png") }
        system("./gradlew", "testDebugUnitTest", "--tests", "com.owlmedia.printbench.ScreenTest",
               "--rerun", chdir: "../android", exception: true)
        NAMES.each { |name| FileUtils.cp("#{source}/#{name}.png", dir) }
      else
        system("../ios/scripts/smoke.sh", exception: true)
        tests = JSON.parse(File.read("output/attachments/manifest.json"))
        tests.flat_map { |test| test.fetch("attachments") }.each do |attachment|
          name = attachment.fetch("suggestedHumanReadableName")[/\Apocket-([a-z-]+)/, 1]
          next unless NAMES.include?(name)
          FileUtils.cp("output/attachments/#{attachment.fetch('exportedFileName')}", "#{dir}/#{name}.png")
        end
      end
      validate(dir)
    end
  end

  def validate(dir)
    NAMES.each do |name|
      file = "#{dir}/#{name}.png"
      raise "Missing screenshot #{file}" unless File.size?(file)
    end
  end

  def record(options)
    selected = targets(options)
    selected.each { |target| validate("output/#{target}") }
    selected.each do |target|
      dir = "baselines/#{target}"
      FileUtils.mkdir_p(dir)
      NAMES.each { |name| FileUtils.cp("output/#{target}/#{name}.png", dir) }
    end
  end

  def compare(options, references: "baselines")
    failures = []
    targets(options).each do |target|
      dir = "output/diffs/#{target}"
      FileUtils.rm_rf(dir)
      validate("output/#{target}")
      validate("#{references}/#{target}")
      NAMES.each do |name|
        path = "#{target}/#{name}.png"
        before = "#{references}/#{path}"
        after = "output/#{path}"
        next if FileUtils.compare_file(before, after)
        expected = ChunkyPNG::Image.from_file(before)
        actual = ChunkyPNG::Image.from_file(after)
        if expected.width != actual.width || expected.height != actual.height
          failures << "#{path} changed dimensions"
          next
        end
        count = 0
        actual.pixels.each_with_index do |pixel, i|
          next if pixel == expected.pixels[i]
          actual.pixels[i] = 0xff00ffff
          count += 1
        end
        next if count.zero?
        FileUtils.mkdir_p(dir)
        actual.save("#{dir}/#{name}.png")
        failures << "#{path} changed #{count} pixels"
      end
    end
    raise failures.join("\n") unless failures.empty?
  end
end
