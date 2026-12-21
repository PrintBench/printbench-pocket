require "fileutils"
require "json"
require "open3"

module Versions
  module_function

  HISTORY = "../releases/history.json"
  PENDING = "../releases/unreleased.json"
  EMPTY = { "shared" => [], "ios" => [], "android" => [] }.freeze
  PROJECTS = {
    ios: ["../ios/PrintBench Pocket.xcodeproj/project.pbxproj", 4,
          /^(\s*MARKETING_VERSION = )([\d.]+);$/, /^(\s*CURRENT_PROJECT_VERSION = )(\d+);$/],
    android: ["../android/app/build.gradle.kts", 1,
              /^(\s*versionName = ")([\d.]+)"$/, /^(\s*versionCode = )(\d+)$/]
  }.freeze

  def validate(version)
    raise "Specify a numeric version (e.g. version:1.2.0)" unless /\A(?:0|[1-9]\d*)(?:\.(?:0|[1-9]\d*)){2}\z/.match?(version.to_s)
    version.to_s
  end

  def notes(changes, platform)
    unless changes.is_a?(Hash) && changes.keys.sort == EMPTY.keys.sort &&
           changes.values.all? { |items| items.is_a?(Array) && items.all? { |s| s.is_a?(String) && !s.strip.empty? && !s.include?("\n") } }
      raise "Expected shared, ios and android lists of nonempty change descriptions"
    end
    (changes["shared"] + changes.fetch(platform.to_s)).map { |s| "- #{s}" }.join("\n")
  end

  def check_history(records)
    raise "Missing baseline" unless records.first == { "version" => "1.0.0", "build" => 1 }
    records.each_cons(2) do |previous, entry|
      version = validate(entry.fetch("version"))
      raise "Version must increase" unless (version.split(".").map(&:to_i) <=> previous["version"].split(".").map(&:to_i)) == 1
      raise "Expected next build number" unless entry["build"] == previous["build"] + 1
      PROJECTS.each_key do |platform|
        raise "Missing #{platform} notes for #{version}" if notes(entry["changes"], platform).empty?
      end
    end
  end

  def check
    records = JSON.parse(File.read(HISTORY))
    check_history(records)
    current = records.last
    PROJECTS.each_value do |path, count, marketing, build|
      source = File.read(path)
      [marketing, build].zip(%w[version build]).each do |pattern, key|
        values = source.scan(pattern).map(&:last)
        expected = current.fetch(key).to_s
        raise "Unexpected or inconsistent #{key} in #{path}, expected #{expected}" unless values == [expected] * count
      end
    end
    pending = JSON.parse(File.read(PENDING))
    notes(pending, :ios)
    [records, pending]
  end

  def check_base(records, base)
    content, status = Open3.capture2("git", "show", "#{base}:releases/history.json")
    raise "Cannot read release history at #{base}" unless status.success?
    previous = JSON.parse(content)
    raise "Keep existing release history intact" unless records.take(previous.size) == previous
    raise "Prepare one release per PR" if records.size > previous.size + 1
  end

  def prepare(version)
    version = validate(version)
    records, pending = check
    number = records.last["build"] + 1
    records << { "version" => version, "build" => number, "changes" => pending }
    check_history(records)

    edits = {}
    PROJECTS.each_value do |path, _, marketing, build|
      source = File.read(path)
      source.gsub!(marketing) { |line| line.sub(Regexp.last_match(2), version) }
      source.gsub!(build) { |line| line.sub(Regexp.last_match(2), number.to_s) }
      edits[path] = source
    end
    edits[HISTORY] = JSON.pretty_generate(records) + "\n"
    edits[PENDING] = JSON.pretty_generate(EMPTY) + "\n"
    edits.each { |path, content| File.write(path, content) }
  end

  def release(platform, tag)
    records, pending = check
    entry = records.last
    expected = (platform == :ios ? "v" : "android-v") + entry["version"]
    raise "Expected #{expected}" unless tag == expected
    raise "Prepare a release before tagging" unless entry["changes"] && pending == EMPTY
    notes(entry["changes"], platform)
  end
end

if $PROGRAM_NAME == __FILE__
  Dir.chdir(__dir__) do
    if ARGV.empty?
      records, = Versions.check
      Versions.check_base(records, ENV["RELEASE_BASE"]) unless ENV["RELEASE_BASE"].to_s.empty?
    else
      platform, tag = ARGV
      output = Versions.release(platform.to_sym, tag)
      sibling = platform == "ios" ? "android-#{tag}" : tag.delete_prefix("android-")
      ref = "refs/tags/#{sibling}"
      if system("git", "show-ref", "--verify", "--quiet", ref)
        head, status = Open3.capture2("git", "rev-parse", "HEAD", "#{ref}^{commit}")
        raise "Tag both platforms on the same commit" unless status.success? && head.lines.map(&:strip).uniq.one?
      end
      puts output
    end
  end
end
